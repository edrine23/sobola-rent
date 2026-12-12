package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.identity.domain.SobolaId;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.Permissions;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Sign-up, sign-in, the profile, password change and the seeded roles, through HTTP. */
class AccountsIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    AuthenticatedUserCache userCache;

    @Autowired
    JdbcClient appJdbc;

    private IdentityTestClient client;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
    }

    private static void assertCode(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value())
                .as(String.valueOf(response.getBody()))
                .isEqualTo(status);
        assertThat(text(response, "code")).isEqualTo(code);
    }

    // ----- sign-up -----

    @Test
    void signingUpCreatesAMemberWithASobolaIdAndSignsThemStraightIn() {
        Person person = Person.random();

        ResponseEntity<JsonNode> response = client.register(person, PASSWORD);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getLocation()).hasToString("/api/v1/me");
        JsonNode user = response.getBody().path("user");
        assertThat(SobolaId.isValid(user.path("sobolaId").asString())).isTrue();
        assertThat(user.path("roles").toString()).isEqualTo("[\"MEMBER\"]");
        assertThat(user.path("phone").asString())
                .isEqualTo("+256" + person.phone().substring(1));
        assertThat(user.path("emailVerified").asBoolean()).isFalse();
        assertThat(response.getBody().path("refreshToken").asString()).isNotBlank();

        ResponseEntity<JsonNode> me = client.me(text(response, "accessToken"));
        assertThat(me.getStatusCode().value()).isEqualTo(200);
        assertThat(me.getBody().path("email").asString()).isEqualTo(person.email());
        assertThat(me.getBody().path("mustChangePassword").asBoolean()).isFalse();
        assertThat(me.getBody().path("permissions").isEmpty()).isTrue();
        assertThat(auditCount("user.registered", user.path("id").asString())).isEqualTo(1);
    }

    @Test
    void invalidInputIsA400ListingEveryBadField() {
        ResponseEntity<JsonNode> response = client.post("/api/v1/auth/register", null, """
                {"firstName":"","lastName":"Akello","email":"not-an-email","phone":"12345","password":"short"}""");

        assertCode(response, 400, "VALIDATION_FAILED");
        List<String> fields = response.getBody()
                .path("errors")
                .valueStream()
                .map(error -> error.path("field").asString())
                .distinct()
                .toList();
        assertThat(fields).contains("firstName", "email", "phone", "password");
    }

    @Test
    void aPasswordContainingTheMembersOwnNameIsRefused() {
        assertCode(client.register(Person.random(), "akello-is-my-password"), 422, "PASSWORD_TOO_PERSONAL");
    }

    @Test
    void anEmailIsTakenWhateverItsCase() {
        Person first = Person.random();
        client.registered(first);
        Person second = new Person(
                "Sam",
                "Okello",
                first.email().toUpperCase(java.util.Locale.ROOT),
                Person.random().phone());

        assertCode(client.register(second, PASSWORD), 409, "EMAIL_ALREADY_REGISTERED");
    }

    @Test
    void aPhoneIsTakenWhateverSpellingItIsTypedIn() {
        Person first = Person.random();
        client.registered(first);
        Person second = new Person(
                "Sam", "Okello", Person.random().email(), "+256" + first.phone().substring(1));

        assertCode(client.register(second, PASSWORD), 409, "PHONE_ALREADY_REGISTERED");
    }

    @Test
    void staffAddressesCannotSelfRegister() {
        Person staff = new Person(
                "Ann", "Namuli", "ann.namuli@sobolarent.com", Person.random().phone());

        assertCode(client.register(staff, PASSWORD), 422, "STAFF_EMAIL_NOT_ALLOWED");
    }

    // ----- sign-in -----

    @Test
    void membersSignInWithEmailInAnyCaseOrPhoneInAnySpelling() {
        Person person = Person.random();
        client.registered(person);
        String local = person.phone();

        for (String identifier : List.of(
                person.email().toUpperCase(java.util.Locale.ROOT),
                local,
                "+256" + local.substring(1),
                "+256 " + local.substring(1, 4) + " " + local.substring(4))) {
            assertThat(client.login(identifier, PASSWORD).getStatusCode().value())
                    .as(identifier)
                    .isEqualTo(200);
        }
    }

    @Test
    void aWrongPasswordAndAnUnknownAccountGetTheSameAnswer() {
        Person person = Person.random();
        client.registered(person);

        ResponseEntity<JsonNode> wrongPassword = client.login(person.email(), "not-the-password-at-all");
        ResponseEntity<JsonNode> unknown = client.login("nobody." + UUID.randomUUID() + "@example.com", PASSWORD);

        assertCode(wrongPassword, 401, "AUTH_INVALID_CREDENTIALS");
        assertCode(unknown, 401, "AUTH_INVALID_CREDENTIALS");
        assertThat(text(wrongPassword, "detail")).isEqualTo(text(unknown, "detail"));
    }

    @Test
    void aSuspendedAccountCannotSignInAndItsLiveTokenStopsWorking() {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        UUID id = UUID.fromString(session.path("user").path("id").asString());

        ownerJdbc().update("UPDATE sobola_rent.user_account SET status = 'SUSPENDED' WHERE id = ?", id);
        userCache.evict(id); // what the suspend use case will do (M5)

        assertCode(client.login(person.email(), PASSWORD), 403, "ACCOUNT_SUSPENDED");
        assertCode(client.me(session.path("accessToken").asString()), 401, "UNAUTHENTICATED");
        assertCode(client.refresh(session.path("refreshToken").asString()), 401, "AUTH_REFRESH_TOKEN_INVALID");
    }

    @Test
    void aSuccessfulSignInIsAudited() {
        Person person = Person.random();
        String id = client.registered(person).path("user").path("id").asString();

        client.login(person.email(), PASSWORD);

        assertThat(auditCount("auth.login_succeeded", id)).isEqualTo(1);
    }

    @Test
    void theProfileNeedsAToken() {
        assertCode(client.me("not-a-token"), 401, "UNAUTHENTICATED");
    }

    // ----- password change -----

    @Test
    void changingThePasswordEndsEveryOtherSessionAndKeepsThisOne() throws InterruptedException {
        Person person = Person.random();
        JsonNode first = client.registered(person);
        JsonNode second = client.login(person.email(), PASSWORD).getBody();
        String newPassword = "green-bananas-under-rain";
        // Token times have one-second precision, and a token from the same second as the change is
        // still accepted (so the new session's token works). Change the password in a later second.
        Thread.sleep(1_100);

        ResponseEntity<JsonNode> changed =
                client.changePassword(first.path("accessToken").asString(), PASSWORD, newPassword);

        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        // Both earlier sessions are over, access tokens included.
        assertCode(client.refresh(first.path("refreshToken").asString()), 401, "AUTH_REFRESH_TOKEN_INVALID");
        assertCode(client.refresh(second.path("refreshToken").asString()), 401, "AUTH_REFRESH_TOKEN_INVALID");
        assertCode(client.me(second.path("accessToken").asString()), 401, "UNAUTHENTICATED");
        // The new session works, and only the new password signs in.
        assertThat(client.me(text(changed, "accessToken")).getStatusCode().value())
                .isEqualTo(200);
        assertThat(client.refresh(text(changed, "refreshToken")).getStatusCode().value())
                .isEqualTo(200);
        assertCode(client.login(person.email(), PASSWORD), 401, "AUTH_INVALID_CREDENTIALS");
        assertThat(client.login(person.email(), newPassword).getStatusCode().value())
                .isEqualTo(200);
    }

    @Test
    void aPasswordChangeNeedsTheCurrentPasswordAndANewOne() {
        Person person = Person.random();
        String token = client.registered(person).path("accessToken").asString();

        assertCode(
                client.changePassword(token, "wrong-current-password", "green-bananas-under-rain"),
                422,
                "CURRENT_PASSWORD_INCORRECT");
        assertCode(client.changePassword(token, PASSWORD, PASSWORD), 422, "PASSWORD_REUSED");
        assertCode(client.changePassword(token, PASSWORD, "password1234"), 400, "VALIDATION_FAILED");
    }

    // ----- seeded vocabulary -----

    @Test
    void thePermissionTableMatchesPermissionsJava() {
        List<String> codes =
                appJdbc.sql("SELECT code FROM permission").query(String.class).list();

        assertThat(new HashSet<>(codes)).isEqualTo(Permissions.all());
    }

    @Test
    void theAppCannotChangeRolesOrPermissions() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> appJdbc.sql(
                                "INSERT INTO role_permission (role_code, permission_code) VALUES ('MEMBER', 'audit:read')")
                        .update())
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    private int auditCount(String action, String targetId) {
        return ownerJdbc()
                .queryForObject(
                        "SELECT count(*) FROM sobola_rent.audit_log WHERE action = ? AND target_id = ?",
                        Integer.class,
                        action,
                        targetId);
    }
}
