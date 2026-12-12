package com.sobolarent.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.idempotency.Idempotency;
import com.sobolarent.platform.ratelimit.RateLimitPolicy;
import com.sobolarent.platform.scheduling.PlatformJobs;
import com.sobolarent.platform.settings.SettingDefinition;
import com.sobolarent.platform.web.RequestIdFilter;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** No double charges, rate limits, the event registry and the jobs, against the real app and Postgres. */
class PlatformSafeguardsIntegrationTest extends AbstractIntegrationTest {

    static final String RATE_LIMITED_PATH = "/api/v1/platform-test/limited";

    record Payment(String phone, long amountUgx) {}

    record Receipt(String reference, long amountUgx) {}

    record SomethingHappened(String id, boolean failListener) {}

    @TestConfiguration
    static class TestBeans {

        static final List<String> RECEIVED = new CopyOnWriteArrayList<>();

        @Bean
        SettingDefinition<Integer> testRequestsPerMinute() {
            return SettingDefinition.integer("TEST_REQUESTS_PER_MINUTE", 2, 1, 100, "Test-only rate limit");
        }

        @Bean
        RateLimitPolicy testRateLimit(SettingDefinition<Integer> testRequestsPerMinute) {
            return new RateLimitPolicy(
                    "platform-test", HttpMethod.GET, RATE_LIMITED_PATH, testRequestsPerMinute, Duration.ofMinutes(1));
        }

        @Bean
        Listener testListener() {
            return new Listener();
        }

        static class Listener {
            @ApplicationModuleListener
            void on(SomethingHappened event) {
                if (event.failListener()) {
                    throw new IllegalStateException("listener failed on purpose");
                }
                RECEIVED.add(event.id());
            }
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    Idempotency idempotency;

    @Autowired
    PlatformJobs jobs;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient appJdbc;

    @Nested
    class NoDoubleCharges {

        private UUID tenant;
        private final Payment payment = new Payment("+256772123456", 450_000);
        private final AtomicInteger charges = new AtomicInteger();

        /** Idempotency records belong to a real account (foreign key since V008). */
        @BeforeEach
        void anAccount() {
            tenant = UUID.randomUUID();
            String random = tenant.toString().replace("-", "").substring(0, 12);
            appJdbc.sql("""
                            INSERT INTO user_account (id, sobola_id, first_name, last_name, email, status)
                            VALUES (?, ?, 'Test', 'Tenant', ?, 'ACTIVE')""")
                    .params(
                            tenant,
                            "SBL-" + random.substring(0, 4).toUpperCase() + "-"
                                    + random.substring(4, 8).toUpperCase(),
                            random + "@example.com")
                    .update();
        }

        private Receipt charge(String key, Payment request) {
            return idempotency.run(tenant, "rent.pay", key, request, Receipt.class, () -> {
                charges.incrementAndGet();
                return new Receipt("PAY-2026-" + charges.get(), request.amountUgx());
            });
        }

        @Test
        void aRetryGetsTheFirstAnswerAndChargesOnce() {
            String key = UUID.randomUUID().toString();
            Receipt first = charge(key, payment);
            Receipt retry = charge(key, payment);

            assertThat(retry).isEqualTo(first);
            assertThat(charges).hasValue(1);
        }

        @Test
        void aNewKeyIsANewPayment() {
            charge(UUID.randomUUID().toString(), payment);
            charge(UUID.randomUUID().toString(), payment);
            assertThat(charges).hasValue(2);
        }

        @Test
        void theSameKeyWithADifferentBodyIsRefused() {
            String key = UUID.randomUUID().toString();
            charge(key, payment);
            assertThatThrownBy(() -> charge(key, new Payment("+256772123456", 900_000)))
                    .isInstanceOfSatisfying(
                            ApiException.BusinessRuleViolation.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.IDEMPOTENCY_KEY_REUSED));
        }

        @Test
        void aRetryWhileTheFirstIsStillRunningIsAConflict() {
            String key = UUID.randomUUID().toString();
            assertThatThrownBy(() -> idempotency.run(
                            tenant, "rent.pay", key, payment, Receipt.class, () -> charge(key, payment)))
                    .isInstanceOfSatisfying(
                            ApiException.Conflict.class,
                            ex -> assertThat(ex.errorCode())
                                    .isEqualTo(CommonErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS));
        }

        @Test
        void aFailedFirstAttemptCanBeRetried() {
            String key = UUID.randomUUID().toString();
            assertThatThrownBy(() -> idempotency.run(tenant, "rent.pay", key, payment, Receipt.class, () -> {
                        throw new IllegalStateException("provider timed out");
                    }))
                    .isInstanceOf(IllegalStateException.class);

            charge(key, payment);
            assertThat(charges).hasValue(1);
        }

        @Test
        void theKeyIsRequiredAndMustBeWellFormed() {
            assertThatThrownBy(() -> charge(null, payment))
                    .isInstanceOfSatisfying(
                            ApiException.BadRequest.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.IDEMPOTENCY_KEY_REQUIRED));
            assertThatThrownBy(() -> charge("short", payment))
                    .isInstanceOfSatisfying(
                            ApiException.BadRequest.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.IDEMPOTENCY_KEY_INVALID));
            assertThat(charges).hasValue(0);
        }

        @Test
        void itRefusesToRunInsideATransaction() {
            assertThatThrownBy(() -> transactions.executeWithoutResult(
                            status -> charge(UUID.randomUUID().toString(), payment)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("outside a transaction");
        }

        @Test
        void expiredAnswersAreCleanedUpByTheJob() {
            String key = UUID.randomUUID().toString();
            charge(key, payment);
            appJdbc.sql("UPDATE idempotency_key SET expires_at = now() - interval '1 minute' WHERE idem_key = ?")
                    .param(key)
                    .update();

            jobs.deleteExpiredIdempotencyKeys();

            assertThat(appJdbc.sql("SELECT count(*) FROM idempotency_key WHERE idem_key = ?")
                            .param(key)
                            .query(Long.class)
                            .single())
                    .isZero();
        }
    }

    @Nested
    class RateLimits {

        @Test
        void refuseWithA429ProblemAndRetryAfter() {
            RestClient http = RestClient.builder()
                    .baseUrl("http://localhost:" + port)
                    .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                    .build();

            // The limit is 2 a minute. The first two pass the limiter (then security answers 401).
            for (int i = 0; i < 2; i++) {
                assertThat(http.get()
                                .uri(RATE_LIMITED_PATH)
                                .retrieve()
                                .toBodilessEntity()
                                .getStatusCode()
                                .value())
                        .isEqualTo(401);
            }
            ResponseEntity<String> refused = http.get()
                    .uri(RATE_LIMITED_PATH)
                    .header(RequestIdFilter.REQUEST_ID_HEADER, "ratelimit-12345678")
                    .retrieve()
                    .toEntity(String.class);

            assertThat(refused.getStatusCode().value()).isEqualTo(429);
            assertThat(refused.getHeaders().getFirst("Retry-After")).isNotBlank();
            assertThat(refused.getBody())
                    .contains("\"code\":\"RATE_LIMITED\"")
                    .contains("\"traceId\":\"ratelimit-12345678\"");
        }
    }

    @Nested
    class ModuleEvents {

        @Test
        void areDeliveredAndRemovedFromTheRegistryOnceHandled() {
            String id = UUID.randomUUID().toString();
            transactions.executeWithoutResult(status -> events.publishEvent(new SomethingHappened(id, false)));

            await().atMost(Duration.ofSeconds(10)).until(() -> TestBeans.RECEIVED.contains(id));
            await().atMost(Duration.ofSeconds(10)).until(() -> publicationsFor(id) == 0);
        }

        @Test
        void stayInTheRegistryWhenTheListenerFails() {
            String id = UUID.randomUUID().toString();
            transactions.executeWithoutResult(status -> events.publishEvent(new SomethingHappened(id, true)));

            await().atMost(Duration.ofSeconds(10)).until(() -> publicationsFor(id) == 1);
            await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3)).until(() -> publicationsFor(id) == 1);

            jobs.resubmitIncompleteEvents(); // too recent to retry yet: still there
            assertThat(publicationsFor(id)).isEqualTo(1);
        }

        private long publicationsFor(String id) {
            return appJdbc.sql("SELECT count(*) FROM event_publication WHERE serialized_event LIKE ?")
                    .param("%" + id + "%")
                    .query(Long.class)
                    .single();
        }
    }

    @Nested
    class Jobs {

        @Test
        void takeTheirLockInTheShedlockTable() {
            jobs.deleteExpiredIdempotencyKeys();

            assertThat(appJdbc.sql("SELECT count(*) FROM shedlock WHERE name = 'platform.idempotency-cleanup'")
                            .query(Long.class)
                            .single())
                    .isEqualTo(1);
        }
    }
}
