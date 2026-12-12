package com.sobolarent.platform.idempotency;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs an operation once, however often the client retries it: above all, payments. The client
 * sends {@code Idempotency-Key: <its own random id, ideally a UUID>}. The first request runs and
 * its answer is kept for 24 hours; a retry with the same key and the same body gets that same
 * answer back, and nothing runs again.
 *
 * <ul>
 *   <li>no key: 400 {@code IDEMPOTENCY_KEY_REQUIRED}; a malformed key: 400 {@code
 *       IDEMPOTENCY_KEY_INVALID};
 *   <li>same key, different body: 422 {@code IDEMPOTENCY_KEY_REUSED} (a client bug, never a retry);
 *   <li>same key while the first request is still running: 409 {@code
 *       IDEMPOTENCY_REQUEST_IN_PROGRESS};
 *   <li>the first request failed: nothing is kept, so a retry runs again.
 * </ul>
 *
 * <p>Keys belong to one user and one operation ({@code scope}, such as {@code subscription.pay}),
 * so two users, or two operations, never clash.
 *
 * <p>The claim and the stored answer use their own short transactions: the claim must be visible
 * to a concurrent retry at once, and must not vanish if the operation rolls back. So {@link #run}
 * must be called outside any transaction, typically from the controller.
 */
@Component
public class Idempotency {

    public static final String HEADER = "Idempotency-Key";
    public static final Duration TIME_TO_LIVE = Duration.ofHours(24);
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{8,100}");
    private static final Pattern SCOPE = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final BusinessClock clock;
    private final TransactionTemplate separate;

    Idempotency(JdbcClient jdbc, JsonMapper json, BusinessClock clock, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.separate = new TransactionTemplate(transactions);
        this.separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * @param scope the operation, a dotted code such as {@code subscription.pay}
     * @param key the client's {@code Idempotency-Key} header (may be null: then a 400)
     * @param request what the client sent; its JSON form is compared on a retry
     * @param resultType how to read a stored answer back
     * @param action the operation; it runs in its own transaction(s), not inside this call's
     */
    public <T> T run(UUID userId, String scope, String key, Object request, Class<T> resultType, Supplier<T> action) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Idempotency.run must be called outside a transaction");
        }
        if (scope == null || !SCOPE.matcher(scope).matches()) {
            throw new IllegalArgumentException("scope must be a dotted code such as 'subscription.pay': " + scope);
        }
        if (key == null || key.isBlank()) {
            throw new ApiException.BadRequest(
                    CommonErrorCode.IDEMPOTENCY_KEY_REQUIRED,
                    "Send an Idempotency-Key header: a random id you reuse only when retrying this same request.");
        }
        if (!KEY.matcher(key).matches()) {
            throw new ApiException.BadRequest(
                    CommonErrorCode.IDEMPOTENCY_KEY_INVALID,
                    "Idempotency-Key must be 8-100 letters, digits, '-' or '_' (a UUID is ideal).");
        }
        String requestHash = TokenHasher.hash(json.writeValueAsString(request));
        Instant now = clock.now();
        if (!claim(userId, scope, key, requestHash, now)) {
            return previousAnswer(userId, scope, key, requestHash, resultType);
        }

        T result;
        try {
            result = action.get();
        } catch (RuntimeException ex) {
            release(userId, scope, key);
            throw ex;
        }
        String answer = json.writeValueAsString(result);
        separate.executeWithoutResult(
                status -> jdbc.sql("""
                        UPDATE idempotency_key SET response_json = ?
                        WHERE user_id = ? AND scope = ? AND idem_key = ?
                        """).params(answer, userId, scope, key).update());
        return result;
    }

    /** Removes answers older than 24 hours; run by {@code PlatformJobs}. @return rows removed */
    public int deleteExpired() {
        return jdbc.sql("DELETE FROM idempotency_key WHERE expires_at <= ?")
                .param(utc(clock.now()))
                .update();
    }

    private boolean claim(UUID userId, String scope, String key, String requestHash, Instant now) {
        Boolean claimed = separate.execute(status -> {
            // An expired answer no longer counts: the key may start over.
            jdbc.sql("DELETE FROM idempotency_key WHERE user_id = ? AND scope = ? AND idem_key = ? AND expires_at <= ?")
                    .params(userId, scope, key, utc(now))
                    .update();
            return jdbc.sql("""
                                    INSERT INTO idempotency_key (user_id, scope, idem_key, request_hash, created_at, expires_at)
                                    VALUES (?, ?, ?, ?, ?, ?)
                                    ON CONFLICT DO NOTHING
                                    """)
                            .params(userId, scope, key, requestHash, utc(now), utc(now.plus(TIME_TO_LIVE)))
                            .update()
                    == 1;
        });
        return Boolean.TRUE.equals(claimed);
    }

    private <T> T previousAnswer(UUID userId, String scope, String key, String requestHash, Class<T> resultType) {
        Optional<StoredAnswer> stored = jdbc.sql("""
                        SELECT request_hash, response_json FROM idempotency_key
                        WHERE user_id = ? AND scope = ? AND idem_key = ?
                        """)
                .params(userId, scope, key)
                .query((rs, row) -> new StoredAnswer(rs.getString("request_hash"), rs.getString("response_json")))
                .optional();
        // Nothing stored: the first attempt failed and released the key a moment ago. Treat it as
        // still running, so the client retries.
        StoredAnswer answer = stored.orElse(new StoredAnswer(requestHash, null));
        if (!requestHash.equals(answer.requestHash())) {
            throw new ApiException.BusinessRuleViolation(
                    CommonErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different request. Use a new key.");
        }
        if (answer.responseJson() == null) {
            throw new ApiException.Conflict(
                    CommonErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS,
                    "This request is still being processed. Wait a moment, then retry with the same key.");
        }
        return json.readValue(answer.responseJson(), resultType);
    }

    private void release(UUID userId, String scope, String key) {
        separate.executeWithoutResult(
                status -> jdbc.sql("DELETE FROM idempotency_key WHERE user_id = ? AND scope = ? AND idem_key = ?")
                        .params(userId, scope, key)
                        .update());
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private record StoredAnswer(String requestHash, String responseJson) {}
}
