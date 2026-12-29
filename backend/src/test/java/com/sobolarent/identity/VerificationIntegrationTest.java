package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.text;
import static com.sobolarent.identity.SentMessages.canonical;
import static com.sobolarent.identity.SentMessages.code;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Verifying email and phone with one-time codes: sending, limits, tries, storage. */
class VerificationIntegrationTest extends AbstractIntegrationTest {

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

    @Test
    void signingUpSendsBothCodesAndEachVerifiesItsChannel() {
        Person person = Person.random();
        String phone = canonical(person.phone());
        JsonNode session = client.registered(person);
        String access = session.path("accessToken").asString();

        String emailCode = sent.nextCode(person.email(), 0);
        String smsCode = sent.nextCode(phone, 0);
        assertThat(sent.next(phone, 0).channel()).isEqualTo("SMS");
        assertThat(sent.next(person.email(), 0).subject()).isEqualTo("Verify your email address for Sobola Rent");

        assertThat(status(client.post("/api/v1/me/verification/email/confirm", access, code(emailCode))))
                .isEqualTo(204);
        ResponseEntity<JsonNode> me = client.me(access);
        assertThat(me.getBody().path("emailVerified").asBoolean()).isTrue();
        assertThat(me.getBody().path("phoneVerified").asBoolean()).isFalse();

        assertThat(status(client.post("/api/v1/me/verification/phone/confirm", access, code(smsCode))))
                .isEqualTo(204);
        assertThat(client.me(access).getBody().path("phoneVerified").asBoolean())
                .isTrue();

        String id = session.path("user").path("id").asString();
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT count(*) FROM sobola_rent.audit_log WHERE target_id = ? AND action IN "
                                        + "('user.email_verified', 'user.phone_verified')",
                                Integer.class,
                                id))
                .isEqualTo(2);
    }

    @Test
    void codesAreStoredOnlyAsKeyedHashes() {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        String emailCode = sent.nextCode(person.email(), 0);

        String stored = ownerJdbc()
                .queryForObject(
                        "SELECT code_hash FROM sobola_rent.verification_code WHERE user_id = ? "
                                + "AND purpose = 'EMAIL_VERIFICATION'",
                        String.class,
                        UUID.fromString(session.path("user").path("id").asString()));
        assertThat(stored).hasSize(64).doesNotContain(emailCode).isNotEqualTo(TokenHasher.hash(emailCode));
    }

    @Test
    void aWrongCodeIsRefusedAndFiveWrongCodesEndIt() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        String right = sent.nextCode(person.email(), 0);
        String wrong = right.equals("000000") ? "111111" : "000000";

        for (int attempt = 1; attempt <= 4; attempt++) {
            ResponseEntity<JsonNode> response =
                    client.post("/api/v1/me/verification/email/confirm", access, code(wrong));
            assertThat(status(response)).isEqualTo(422);
            assertThat(text(response, "code")).isEqualTo("VERIFICATION_CODE_INVALID");
        }
        assertThat(text(client.post("/api/v1/me/verification/email/confirm", access, code(wrong)), "code"))
                .isEqualTo("VERIFICATION_CODE_EXPIRED");
        // Even the right code is useless now: a new one must be requested.
        assertThat(text(client.post("/api/v1/me/verification/email/confirm", access, code(right)), "code"))
                .isEqualTo("VERIFICATION_CODE_EXPIRED");
        assertThat(client.me(access).getBody().path("emailVerified").asBoolean())
                .isFalse();
    }

    @Test
    void anExpiredCodeIsRefused() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        String right = sent.nextCode(person.email(), 0);
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.verification_code SET created_at = created_at - interval '16 minutes', "
                                + "expires_at = expires_at - interval '16 minutes' WHERE target = ?",
                        person.email());

        assertThat(text(client.post("/api/v1/me/verification/email/confirm", access, code(right)), "code"))
                .isEqualTo("VERIFICATION_CODE_EXPIRED");
    }

    @Test
    void aMalformedCodeIsA400AndCostsNoTry() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();

        ResponseEntity<JsonNode> response = client.post("/api/v1/me/verification/email/confirm", access, code("12ab"));
        assertThat(status(response)).isEqualTo(400);
        assertThat(text(response, "code")).isEqualTo("VALIDATION_FAILED");
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT attempts FROM sobola_rent.verification_code WHERE target = ?",
                                Integer.class,
                                person.email()))
                .isZero();
    }

    @Test
    void resendingWaitsForTheCooldownThenReplacesTheOldCode() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        String first = sent.nextCode(person.email(), 0);

        ResponseEntity<JsonNode> tooSoon = client.post("/api/v1/me/verification/email", access, "{}");
        assertThat(status(tooSoon)).isEqualTo(429);
        assertThat(tooSoon.getHeaders().getFirst("Retry-After")).isNotBlank();
        assertThat(text(tooSoon, "code")).isEqualTo("VERIFICATION_SEND_LIMIT");

        ageCodes(person.email());
        assertThat(status(client.post("/api/v1/me/verification/email", access, "{}")))
                .isEqualTo(202);
        String second = sent.nextCode(person.email(), 1);

        if (!first.equals(second)) {
            assertThat(text(client.post("/api/v1/me/verification/email/confirm", access, code(first)), "code"))
                    .isEqualTo("VERIFICATION_CODE_INVALID");
        }
        assertThat(status(client.post("/api/v1/me/verification/email/confirm", access, code(second))))
                .isEqualTo(204);
    }

    @Test
    void atMostFiveCodesAnHourForOnePurpose() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        for (int resend = 1; resend <= 4; resend++) { // sign-up sent the first
            ageCodes(person.email());
            assertThat(status(client.post("/api/v1/me/verification/email", access, "{}")))
                    .isEqualTo(202);
        }
        // Past the cooldown but still within the hour: refused.
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.verification_code SET created_at = created_at - interval '2 minutes' "
                                + "WHERE target = ?",
                        person.email());
        ResponseEntity<JsonNode> sixth = client.post("/api/v1/me/verification/email", access, "{}");
        assertThat(status(sixth)).isEqualTo(429);
        assertThat(text(sixth, "code")).isEqualTo("VERIFICATION_SEND_LIMIT");
    }

    @Test
    void anAlreadyVerifiedChannelSendsNothing() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        client.post("/api/v1/me/verification/email/confirm", access, code(sent.nextCode(person.email(), 0)));

        assertThat(status(client.post("/api/v1/me/verification/email", access, "{}")))
                .isEqualTo(204);
        assertThat(status(client.post("/api/v1/me/verification/email/confirm", access, code("123456"))))
                .isEqualTo(204);
        sent.assertNothingNew(person.email(), 1);
    }

    @Test
    void aCodeForOnePurposeDoesNotWorkForAnother() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        String emailCode = sent.nextCode(person.email(), 0);

        assertThat(text(client.post("/api/v1/me/verification/phone/confirm", access, code(emailCode)), "code"))
                .isIn("VERIFICATION_CODE_INVALID", "VERIFICATION_CODE_EXPIRED");
        assertThat(client.me(access).getBody().path("phoneVerified").asBoolean())
                .isFalse();
    }

    @Test
    void verificationNeedsASession() {
        assertThat(status(client.post("/api/v1/me/verification/email", null, "{}")))
                .isEqualTo(401);
        assertThat(status(client.post("/api/v1/me/verification/phone/confirm", null, code("123456"))))
                .isEqualTo(401);
    }

    /** Moves this target's codes 2 minutes into the past, past the 60 s resend cooldown. */
    private static void ageCodes(String target) {
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.verification_code SET created_at = created_at - interval '2 minutes', "
                                + "expires_at = expires_at - interval '2 minutes' WHERE target = ?",
                        target);
    }
}
