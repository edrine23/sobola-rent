package com.sobolarent.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.settings.SettingDefinition;
import com.sobolarent.platform.settings.SettingView;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.validation.MinimumAge;
import com.sobolarent.platform.validation.StrongPassword;
import com.sobolarent.platform.validation.ValidUgandaPhone;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** Audit trail, settings and validation messages, against the real application and Postgres. */
class PlatformRecordsIntegrationTest extends AbstractIntegrationTest {

    static final SettingDefinition<Integer> TEST_LIMIT =
            SettingDefinition.integer("TEST_PLATFORM_LIMIT", 5, 1, 50, "A limit used only by tests");

    @TestConfiguration
    static class TestSettings {
        @Bean
        SettingDefinition<Integer> testPlatformLimit() {
            return TEST_LIMIT;
        }
    }

    @Autowired
    AuditTrail auditTrail;

    @Autowired
    Settings settings;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient appJdbc;

    @Autowired
    Validator validator;

    private final UUID admin = UUID.randomUUID();

    private long auditRows(String action, String targetId) {
        return appJdbc.sql("SELECT count(*) FROM audit_log WHERE action = ? AND target_id = ?")
                .params(action, targetId)
                .query(Long.class)
                .single();
    }

    @Nested
    class TheAuditTrail {

        @Test
        void recordsWhoDidWhatWithSecretsRedacted() {
            String target = UUID.randomUUID().toString();
            transactions.executeWithoutResult(status -> auditTrail.record(
                    Actor.user(admin), "user.suspended", "USER", target, Map.of("reason", "fraud", "password", "x")));

            Map<String, Object> row = appJdbc.sql(
                            "SELECT actor_type, actor_id, details::text AS details FROM audit_log WHERE target_id = ?")
                    .param(target)
                    .query()
                    .singleRow();
            assertThat(row.get("actor_type")).isEqualTo("USER");
            assertThat(row.get("actor_id")).isEqualTo(admin);
            assertThat((String) row.get("details"))
                    .contains("\"reason\": \"fraud\"")
                    .contains("[REDACTED]")
                    .doesNotContain("\"x\"");
        }

        @Test
        void refusesToRunOutsideATransaction() {
            assertThatThrownBy(() -> auditTrail.record(Actor.system(), "job.ran", null, null, null))
                    .isInstanceOf(IllegalTransactionStateException.class);
        }

        @Test
        void rollsBackWithTheChangeItDescribes() {
            String target = UUID.randomUUID().toString();
            transactions.executeWithoutResult(status -> {
                auditTrail.record(Actor.system(), "job.ran", "JOB", target, null);
                status.setRollbackOnly();
            });
            assertThat(auditRows("job.ran", target)).isZero();
        }

        @Test
        void refusesBadActionCodes() {
            assertThatThrownBy(() -> transactions.executeWithoutResult(
                            status -> auditTrail.record(Actor.system(), "UserSuspended", null, null, null)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void isAppendOnlyForTheApp() {
            seedOneRow();
            assertThatThrownBy(() ->
                            appJdbc.sql("UPDATE audit_log SET action = 'x.y'").update())
                    .rootCause()
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> appJdbc.sql("DELETE FROM audit_log").update())
                    .rootCause()
                    .hasMessageContaining("permission denied");
        }

        @Test
        void isAppendOnlyEvenForTheOwner() {
            seedOneRow();
            assertThatThrownBy(() -> ownerJdbc().update("UPDATE audit_log SET action = 'x.y'"))
                    .rootCause()
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> ownerJdbc().update("DELETE FROM audit_log"))
                    .rootCause()
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> ownerJdbc().execute("TRUNCATE audit_log"))
                    .rootCause()
                    .hasMessageContaining("append-only");
        }

        private void seedOneRow() {
            transactions.executeWithoutResult(
                    status -> auditTrail.record(Actor.system(), "test.seeded", null, null, null));
        }
    }

    @Nested
    class TheSettings {

        @AfterEach
        void resetTheTestSetting() {
            settings.reset(TEST_LIMIT, Actor.user(admin));
        }

        @Test
        void returnTheDefaultFromCodeUntilAnAdminOverridesIt() {
            assertThat(settings.get(TEST_LIMIT)).isEqualTo(5);

            settings.set(TEST_LIMIT, 12, Actor.user(admin));
            assertThat(settings.get(TEST_LIMIT)).isEqualTo(12);

            settings.reset(TEST_LIMIT, Actor.user(admin));
            assertThat(settings.get(TEST_LIMIT)).isEqualTo(5);
        }

        @Test
        void auditEveryChangeWithTheOldAndNewValue() {
            settings.set(TEST_LIMIT, 7, Actor.user(admin));
            settings.set(TEST_LIMIT, 7, Actor.user(admin)); // no change: not audited again

            String details = appJdbc.sql("""
                            SELECT details::text FROM audit_log
                            WHERE action = 'setting.changed' AND target_id = 'TEST_PLATFORM_LIMIT' AND actor_id = ?
                            """).param(admin).query(String.class).single();
            assertThat(details).contains("\"old\": \"5\"").contains("\"new\": \"7\"");
        }

        @Test
        void refuseValuesOutsideTheAllowedRange() {
            assertThatThrownBy(() -> settings.set(TEST_LIMIT, 99, Actor.user(admin)))
                    .isInstanceOf(ApiException.BadRequest.class)
                    .hasMessageContaining("between 1 and 50");
            assertThat(settings.get(TEST_LIMIT)).isEqualTo(5);
        }

        @Test
        void keepTheOldValueWhenTheChangeRollsBack() {
            assertThat(settings.get(TEST_LIMIT)).isEqualTo(5); // now cached
            transactions.executeWithoutResult(status -> {
                settings.set(TEST_LIMIT, 20, Actor.user(admin));
                status.setRollbackOnly();
            });
            assertThat(settings.get(TEST_LIMIT)).isEqualTo(5);
        }

        @Test
        void listShowsDefaultsAndOverrides() {
            settings.set(TEST_LIMIT, 9, Actor.user(admin));
            SettingView view = settings.list().stream()
                    .filter(setting -> setting.key().equals("TEST_PLATFORM_LIMIT"))
                    .findFirst()
                    .orElseThrow();
            assertThat(view)
                    .isEqualTo(new SettingView(
                            "TEST_PLATFORM_LIMIT", "INTEGER", "A limit used only by tests", "5", "9", true));
        }
    }

    @Nested
    class ValidationMessages {

        record SignUp(
                @ValidUgandaPhone String phone,
                @StrongPassword String password,
                @MinimumAge LocalDate dateOfBirth) {}

        @Test
        void comeFromTheMessageBundle() {
            Set<String> messages = messagesFor(new SignUp("0392123456", "short", LocalDate.of(2020, 1, 1)));

            assertThat(messages)
                    .contains(
                            "Enter a Ugandan mobile number, for example +256772123456 or 0772123456.",
                            "Use at least 12 characters.",
                            "You must be at least 18 years old.");
        }

        @Test
        void acceptAValidSignUp() {
            assertThat(messagesFor(new SignUp("0772123456", "matooke under the mango tree", LocalDate.of(1990, 5, 1))))
                    .isEmpty();
        }

        private Set<String> messagesFor(Object request) {
            return validator.validate(request).stream()
                    .map(ConstraintViolation::getMessage)
                    .collect(Collectors.toSet());
        }
    }
}
