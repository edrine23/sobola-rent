package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static com.sobolarent.identity.SentMessages.canonical;
import static com.sobolarent.identity.SentMessages.code;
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

/** Changing my email or phone: password, a code to the new value, then the change. */
class ContactChangeIntegrationTest extends AbstractIntegrationTest {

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

    private static String changeEmail(String password, String newEmail) {
        return "{\"password\":\"%s\",\"newEmail\":\"%s\"}".formatted(password, newEmail);
    }

    @Test
    void anEmailChangeAppliesOnlyWhenTheNewAddressConfirms() throws InterruptedException {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        String access = session.path("accessToken").asString();
        sent.next(person.email(), 0);
        String newEmail = "new." + person.email();

        assertThat(status(client.post("/api/v1/me/email", access, changeEmail(PASSWORD, newEmail))))
                .isEqualTo(202);
        String code = sent.nextCode(newEmail, 0);
        assertThat(sent.next(newEmail, 0).subject()).isEqualTo("Confirm your new email address for Sobola Rent");
        // Nothing changed yet: the old address still signs in.
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(200);
        Thread.sleep(1_100); // the cut-off spares tokens issued in its own second (JWT times are whole seconds)

        ResponseEntity<JsonNode> confirmed = client.post("/api/v1/me/email/confirm", access, code(code));
        assertThat(status(confirmed)).isEqualTo(200);
        assertThat(confirmed.getBody().path("user").path("email").asString()).isEqualTo(newEmail);
        assertThat(confirmed.getBody().path("user").path("emailVerified").asBoolean())
                .isTrue();

        assertThat(status(client.refresh(session.path("refreshToken").asString())))
                .isEqualTo(401);
        assertThat(status(client.me(access))).isEqualTo(401);
        assertThat(client.me(text(confirmed, "accessToken"))
                        .getBody()
                        .path("email")
                        .asString())
                .isEqualTo(newEmail);
        assertThat(status(client.login(newEmail, PASSWORD))).isEqualTo(200);
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(401);
        assertThat(sent.next(person.email(), 1).body())
                .contains("email address on your Sobola Rent account was changed");
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT count(*) FROM sobola_rent.refresh_token WHERE user_id = ? "
                                        + "AND revoked_reason = 'CONTACT_CHANGED'",
                                Integer.class,
                                UUID.fromString(session.path("user").path("id").asString())))
                .isPositive();
    }

    @Test
    void aPhoneChangeIsConfirmedBySmsAndTheOldNumberIsTold() {
        Person person = Person.random();
        String oldPhone = canonical(person.phone());
        String access = client.registered(person).path("accessToken").asString();
        sent.next(oldPhone, 0);
        Person other = Person.random();
        String newPhone = canonical(other.phone());

        assertThat(status(client.post(
                        "/api/v1/me/phone",
                        access,
                        "{\"password\":\"%s\",\"newPhone\":\"%s\"}".formatted(PASSWORD, other.phone()))))
                .isEqualTo(202);
        ResponseEntity<JsonNode> confirmed =
                client.post("/api/v1/me/phone/confirm", access, code(sent.nextCode(newPhone, 0)));
        assertThat(status(confirmed)).isEqualTo(200);
        assertThat(confirmed.getBody().path("user").path("phone").asString()).isEqualTo(newPhone);
        assertThat(confirmed.getBody().path("user").path("phoneVerified").asBoolean())
                .isTrue();
        assertThat(sent.next(oldPhone, 1).body()).contains("phone number was changed");
    }

    @Test
    void theRequestNeedsTheRightPasswordAndAFreeNewAddress() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        Person taken = Person.random();
        client.registered(taken);

        assertThat(text(
                        client.post(
                                "/api/v1/me/email",
                                access,
                                changeEmail("wrong-password-entirely", "free." + person.email())),
                        "code"))
                .isEqualTo("CURRENT_PASSWORD_INCORRECT");
        ResponseEntity<JsonNode> conflict =
                client.post("/api/v1/me/email", access, changeEmail(PASSWORD, taken.email()));
        assertThat(status(conflict)).isEqualTo(409);
        assertThat(text(conflict, "code")).isEqualTo("EMAIL_ALREADY_REGISTERED");
        assertThat(text(
                        client.post(
                                "/api/v1/me/email",
                                access,
                                changeEmail(PASSWORD, person.email().toUpperCase())),
                        "code"))
                .isEqualTo("CONTACT_UNCHANGED");
        assertThat(text(client.post("/api/v1/me/email", access, changeEmail(PASSWORD, "jane@sobolarent.com")), "code"))
                .isEqualTo("STAFF_EMAIL_NOT_ALLOWED");
        assertThat(text(
                        client.post(
                                "/api/v1/me/phone",
                                access,
                                "{\"password\":\"%s\",\"newPhone\":\"%s\"}".formatted(PASSWORD, taken.phone())),
                        "code"))
                .isEqualTo("PHONE_ALREADY_REGISTERED");
    }

    @Test
    void ifTheNewAddressIsTakenBeforeConfirmationTheChangeIsRefused() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        String wanted = "wanted." + person.email();

        assertThat(status(client.post("/api/v1/me/email", access, changeEmail(PASSWORD, wanted))))
                .isEqualTo(202);
        String code = sent.nextCode(wanted, 0);
        Person quicker = Person.random();
        assertThat(status(client.register(
                        new Person(quicker.firstName(), quicker.lastName(), wanted, quicker.phone()), PASSWORD)))
                .isEqualTo(201);

        ResponseEntity<JsonNode> response = client.post("/api/v1/me/email/confirm", access, code(code));
        assertThat(status(response)).isEqualTo(409);
        assertThat(text(response, "code")).isEqualTo("EMAIL_ALREADY_REGISTERED");
        assertThat(client.me(access).getBody().path("email").asString()).isEqualTo(person.email());
    }

    @Test
    void aWrongCodeChangesNothing() {
        Person person = Person.random();
        String access = client.registered(person).path("accessToken").asString();
        String newEmail = "other." + person.email();
        client.post("/api/v1/me/email", access, changeEmail(PASSWORD, newEmail));
        String right = sent.nextCode(newEmail, 0);

        ResponseEntity<JsonNode> response =
                client.post("/api/v1/me/email/confirm", access, code(right.equals("000000") ? "111111" : "000000"));
        assertThat(status(response)).isEqualTo(422);
        assertThat(text(response, "code")).isEqualTo("VERIFICATION_CODE_INVALID");
        assertThat(client.me(access).getBody().path("email").asString()).isEqualTo(person.email());
    }

    @Test
    void contactChangesNeedASession() {
        assertThat(status(client.post("/api/v1/me/email", null, changeEmail(PASSWORD, "a@example.com"))))
                .isEqualTo(401);
        assertThat(status(client.post("/api/v1/me/phone/confirm", null, code("123456"))))
                .isEqualTo(401);
    }
}
