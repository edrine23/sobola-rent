package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static com.sobolarent.identity.SentMessages.canonical;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** "Forgot password" and resetting it with a code. */
class PasswordRecoveryIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_PASSWORD = "seven-blue-boda-bodas-at-dawn";

    @LocalServerPort
    int port;

    @Autowired
    LogNotificationSender sender;

    private IdentityTestClient client;
    private SentMessages sent;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
        sent = new SentMessages(sender);
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    private ResponseEntity<JsonNode> forgot(String identifier) {
        return client.post("/api/v1/auth/password/forgot", null, "{\"identifier\":\"" + identifier + "\"}");
    }

    private ResponseEntity<JsonNode> reset(String identifier, String code, String newPassword) {
        return client.post(
                "/api/v1/auth/password/reset",
                null,
                "{\"identifier\":\"%s\",\"code\":\"%s\",\"newPassword\":\"%s\"}"
                        .formatted(identifier, code, newPassword));
    }

    @Test
    void resetByPhoneEndsEverySessionVerifiesThePhoneAndWarnsTheEmail() throws InterruptedException {
        Person person = Person.random();
        String phone = canonical(person.phone());
        JsonNode session = client.registered(person);
        sent.next(phone, 0); // the sign-up codes
        sent.next(person.email(), 0);

        assertThat(status(forgot(person.phone()))).isEqualTo(202);
        String code = sent.nextCode(phone, 1);
        assertThat(sent.next(phone, 1).body()).contains("password reset code");
        Thread.sleep(1_100); // the cut-off spares tokens issued in its own second (JWT times are whole seconds)

        assertThat(status(reset(person.phone(), code, NEW_PASSWORD))).isEqualTo(204);

        assertThat(status(client.refresh(session.path("refreshToken").asString())))
                .isEqualTo(401);
        // Live access tokens stop too.
        assertThat(status(client.me(session.path("accessToken").asString()))).isEqualTo(401);
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(401);
        ResponseEntity<JsonNode> fresh = client.login(person.email(), NEW_PASSWORD);
        assertThat(status(fresh)).isEqualTo(200);
        JsonNode me = client.me(text(fresh, "accessToken")).getBody();
        assertThat(me.path("phoneVerified").asBoolean()).isTrue();
        assertThat(me.path("emailVerified").asBoolean()).isFalse();
        assertThat(sent.next(person.email(), 1).body()).contains("password was changed");

        // A code works once.
        assertThat(text(reset(person.phone(), code, "another-long-unused-phrase"), "code"))
                .isEqualTo("VERIFICATION_CODE_EXPIRED");
    }

    @Test
    void resetByEmailWarnsThePhone() {
        Person person = Person.random();
        String phone = canonical(person.phone());
        client.registered(person);
        sent.next(phone, 0);

        forgot(person.email().toUpperCase());
        assertThat(sent.next(person.email(), 1).subject()).isEqualTo("Your Sobola Rent password reset code");
        assertThat(status(reset(person.email(), sent.nextCode(person.email(), 1), NEW_PASSWORD)))
                .isEqualTo(204);
        assertThat(sent.next(phone, 1).body()).contains("password was changed");
    }

    @Test
    void forgotAnswersTheSameForUnknownAndSuspendedAccountsAndSendsNothing() {
        assertThat(status(forgot("nobody-" + UUID.randomUUID() + "@example.com")))
                .isEqualTo(202);
        assertThat(status(forgot("not an identifier"))).isEqualTo(202);

        Person person = Person.random();
        JsonNode session = client.registered(person);
        sent.next(person.email(), 0);
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.user_account SET status = 'SUSPENDED' WHERE id = ?",
                        UUID.fromString(session.path("user").path("id").asString()));

        assertThat(status(forgot(person.email()))).isEqualTo(202);
        sent.assertNothingNew(person.email(), 1);
    }

    @Test
    void aSendLimitIsSilentToo() {
        Person person = Person.random();
        client.registered(person);
        sent.next(person.email(), 0);
        forgot(person.email());
        sent.next(person.email(), 1);

        assertThat(status(forgot(person.email()))).isEqualTo(202); // within the 60 s cooldown
        sent.assertNothingNew(person.email(), 2);
    }

    @Test
    void resetForAnUnknownAccountLooksLikeAWrongCode() {
        ResponseEntity<JsonNode> response =
                reset("ghost-" + UUID.randomUUID() + "@example.com", "123456", NEW_PASSWORD);
        assertThat(status(response)).isEqualTo(422);
        assertThat(text(response, "code")).isEqualTo("VERIFICATION_CODE_INVALID");
    }

    @Test
    void aWrongCodeIsCountedAndFiveEndIt() {
        Person person = Person.random();
        client.registered(person);
        sent.next(person.email(), 0);
        forgot(person.email());
        String right = sent.nextCode(person.email(), 1);
        String wrong = right.equals("000000") ? "111111" : "000000";

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThat(text(reset(person.email(), wrong, NEW_PASSWORD), "code")).isEqualTo("VERIFICATION_CODE_INVALID");
        }
        assertThat(text(reset(person.email(), wrong, NEW_PASSWORD), "code")).isEqualTo("VERIFICATION_CODE_EXPIRED");
        assertThat(text(reset(person.email(), right, NEW_PASSWORD), "code")).isEqualTo("VERIFICATION_CODE_EXPIRED");
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(200);
    }

    @Test
    void reusingTheCurrentPasswordIsRefusedAndTheCodeSurvives() {
        Person person = Person.random();
        client.registered(person);
        sent.next(person.email(), 0);
        forgot(person.email());
        String code = sent.nextCode(person.email(), 1);

        assertThat(text(reset(person.email(), code, PASSWORD), "code")).isEqualTo("PASSWORD_REUSED");
        assertThat(status(reset(person.email(), code, NEW_PASSWORD))).isEqualTo(204);
    }

    @Test
    void aSuccessfulResetLiftsTheSignInLockout() {
        Person person = Person.random();
        client.registered(person);
        sent.next(person.email(), 0);
        for (int i = 0; i < 5; i++) {
            client.login(person.email(), "definitely-not-the-password");
        }
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(429);

        forgot(person.email());
        assertThat(status(reset(person.email(), sent.nextCode(person.email(), 1), NEW_PASSWORD)))
                .isEqualTo(204);

        assertThat(status(client.login(person.email(), NEW_PASSWORD))).isEqualTo(200);
    }

    @Test
    void theNewPasswordFollowsThePolicy() {
        Person person = Person.random();
        client.registered(person);
        sent.next(person.email(), 0);
        forgot(person.email());
        String code = sent.nextCode(person.email(), 1);

        assertThat(status(reset(person.email(), code, "short"))).isEqualTo(400);
        assertThat(text(reset(person.email(), code, "akello-is-my-family-name"), "code"))
                .isEqualTo("PASSWORD_TOO_PERSONAL");
    }
}
