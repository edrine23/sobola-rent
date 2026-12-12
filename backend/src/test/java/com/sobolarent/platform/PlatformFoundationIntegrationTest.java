package com.sobolarent.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.support.SequenceGenerator;
import com.sobolarent.platform.support.SequenceSpec;
import com.sobolarent.platform.web.RequestIdFilter;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Year;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** The M1 platform pieces that need the running application and a real Postgres. */
class PlatformFoundationIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    SequenceGenerator sequences;

    @Autowired
    AdvisoryLocks locks;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient appJdbc;

    @BeforeAll
    static void createTestSequence() {
        ownerJdbc().execute("CREATE SEQUENCE IF NOT EXISTS sobola_rent.platform_test_seq");
    }

    private RestClient http() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    @Test
    void echoesTheCallersRequestId() {
        ResponseEntity<String> response = http().get()
                .uri("/actuator/health")
                .header(RequestIdFilter.REQUEST_ID_HEADER, "postman-12345678")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getHeaders().getFirst(RequestIdFilter.REQUEST_ID_HEADER))
                .isEqualTo("postman-12345678");
    }

    @Test
    void securityRefusalsUseTheProblemFormat() {
        ResponseEntity<String> response = http().get()
                .uri("/api/v1/anything")
                .header(RequestIdFilter.REQUEST_ID_HEADER, "postman-87654321")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getHeaders().getContentType()).hasToString("application/problem+json");
        assertThat(response.getBody())
                .contains("\"code\":\"UNAUTHENTICATED\"")
                .contains("\"traceId\":\"postman-87654321\"");
    }

    @Test
    void referencesCarryTheKampalaYearAndIncrease() {
        SequenceSpec spec = new SequenceSpec("platform_test_seq", "TST", 6);
        String first = sequences.next(spec);
        String second = sequences.next(spec);

        String year = Integer.toString(Year.now(ZoneId.of("Africa/Kampala")).getValue());
        assertThat(first).matches("TST-" + year + "-\\d{6}");
        assertThat(second).isGreaterThan(first);
    }

    @Test
    void advisoryLocksAreHeldUntilTheTransactionEnds() {
        String name = "platform.test-lock";
        transactions.executeWithoutResult(status -> {
            locks.lock(name);
            assertThat(tryLockFromAnotherConnection(name)).isFalse();
        });
        assertThat(tryLockFromAnotherConnection(name)).isTrue();
    }

    @Test
    void advisoryLocksRefuseToRunOutsideATransaction() {
        assertThatThrownBy(() -> locks.lock("platform.no-transaction"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void theAppRoleCannotReadMigrationHistory() {
        assertThatThrownBy(() -> appJdbc.sql("SELECT count(*) FROM flyway_schema_history")
                        .query(Long.class)
                        .single())
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    @Test
    void appendOnlyTablesRejectUpdatesAndDeletes() {
        ownerJdbc().execute("CREATE TABLE IF NOT EXISTS sobola_rent.platform_test_log (line text)");
        ownerJdbc()
                .execute(
                        "CREATE OR REPLACE TRIGGER platform_test_log_append_only BEFORE UPDATE OR DELETE"
                                + " ON sobola_rent.platform_test_log FOR EACH ROW EXECUTE FUNCTION sobola_rent.reject_modification()");
        appJdbc.sql("INSERT INTO platform_test_log (line) VALUES ('kept')").update();

        assertThatThrownBy(() -> appJdbc.sql("UPDATE platform_test_log SET line = 'changed'")
                        .update())
                .rootCause()
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> appJdbc.sql("DELETE FROM platform_test_log").update())
                .rootCause()
                .hasMessageContaining("append-only");
    }

    /**
     * Tries the same lock from another session (a fresh owner connection, in auto-commit mode), so
     * it competes with the app's transaction. If it gets the lock, it releases it at once.
     */
    private static boolean tryLockFromAnotherConnection(String name) {
        return Boolean.TRUE.equals(ownerJdbc()
                .queryForObject("SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))", Boolean.class, name));
    }
}
