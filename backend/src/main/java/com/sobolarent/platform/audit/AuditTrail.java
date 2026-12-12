package com.sobolarent.platform.audit;

import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the append-only audit log: every staff action and every read of sensitive data (full
 * NIN, ID photos, payments).
 *
 * <p>It must run inside the caller's transaction (propagation MANDATORY), so an entry commits or
 * rolls back together with the change it describes. Calling it without a transaction fails at
 * once.
 *
 * <p>Actions are lower-case dotted codes owned by the calling module, such as {@code
 * user.suspended} or {@code setting.changed}. Never put secrets or full national IDs in details:
 * they are redacted as a safety net (see {@link AuditDetails}), but do not rely on it.
 */
@Component
public class AuditTrail {

    private static final Pattern ACTION = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final BusinessClock clock;

    AuditTrail(JdbcClient jdbc, JsonMapper json, BusinessClock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param action a dotted code such as {@code user.suspended} (at most 100 characters)
     * @param targetType what was acted on, such as {@code USER} (optional, at most 50)
     * @param targetId which one (optional, at most 100)
     * @param details extra facts, such as old and new values (optional)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Actor actor, String action, String targetType, String targetId, Map<String, ?> details) {
        Objects.requireNonNull(actor, "actor");
        if (action == null || action.length() > 100 || !ACTION.matcher(action).matches()) {
            throw new IllegalArgumentException(
                    "action must be a lower-case dotted code such as 'user.suspended' (max 100): " + action);
        }
        requireLength(targetType, "targetType", 50);
        requireLength(targetId, "targetId", 100);
        String detailsJson =
                details == null || details.isEmpty() ? null : json.writeValueAsString(AuditDetails.sanitize(details));
        RequestMetadata origin = RequestMetadata.current();
        Instant now = clock.now();

        jdbc.sql("""
                        INSERT INTO audit_log (id, occurred_at, actor_type, actor_id, action, target_type, target_id,
                                               details, ip_address, user_agent, client_platform, app_version, trace_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?)
                        """)
                .params(
                        UuidV7.generate(now),
                        OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
                        actor.type().name(),
                        actor.id(),
                        action,
                        targetType,
                        targetId,
                        detailsJson,
                        origin.ipAddress(),
                        origin.userAgent(),
                        origin.clientPlatform(),
                        origin.appVersion(),
                        origin.traceId())
                .update();
    }

    private static void requireLength(String value, String name, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(name + " is longer than " + maxLength + " characters");
        }
    }
}
