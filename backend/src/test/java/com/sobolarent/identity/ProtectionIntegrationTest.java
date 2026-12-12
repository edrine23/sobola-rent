package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.identity.config.IdentitySettings;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Wrong-password lockout, per-IP limits, my sessions, log out everywhere and the session cap. */
class ProtectionIntegrationTest extends AbstractIntegrationTest {

    private static final String WRONG = "definitely-not-the-password";
    private static final String SESSIONS = "/api/v1/me/sessions";

    @LocalServerPort
    int port;

    @Autowired
    Settings settings;

    @Autowired
    JdbcClient jdbc;

    private IdentityTestClient client;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
    }

    @AfterEach
    void resetSettings() {
        settings.reset(IdentitySettings.LOGIN_PER_IP_PER_MINUTE, Actor.system());
        settings.reset(IdentitySettings.MAX_SESSIONS_PER_USER, Actor.system());
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    // ----- wrong-password lockout -----

    @Test
    void fiveWrongPasswordsLockSignInEvenWithTheRightOne() {
        Person person = Person.random();
        client.registered(person);
        for (int i = 0; i < 5; i++) {
            assertThat(status(client.login(person.email(), WRONG))).isEqualTo(401);
        }

        ResponseEntity<JsonNode> locked = client.login(person.email(), PASSWORD);

        assertThat(status(locked)).isEqualTo(429);
        assertThat(text(locked, "code")).isEqualTo("AUTH_TOO_MANY_ATTEMPTS");
        assertThat(Long.parseLong(locked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)))
                .isBetween(1L, 15 * 60L);
        assertThat(auditCount(
                        "auth.login_locked",
                        TokenHasher.hash("login:" + person.email().toLowerCase())))
                .isEqualTo(1);
    }

    @Test
    void theLockFollowsThePersonHoweverTheEmailIsTyped() {
        Person person = Person.random();
        client.registered(person);
        for (int i = 0; i < 5; i++) {
            client.login(person.email().toUpperCase(), WRONG);
        }

        assertThat(status(client.login(" " + person.email() + " ", PASSWORD))).isEqualTo(429);
        // The phone is a different identifier: the owner can still get in that way.
        assertThat(status(client.login(person.phone(), PASSWORD))).isEqualTo(200);
    }

    @Test
    void unknownAccountsAreLockedExactlyLikeRealOnes() {
        String nobody = "nobody." + UUID.randomUUID() + "@example.com";
        for (int i = 0; i < 5; i++) {
            assertThat(status(client.login(nobody, WRONG))).isEqualTo(401);
        }

        ResponseEntity<JsonNode> locked = client.login(nobody, WRONG);

        assertThat(status(locked)).isEqualTo(429);
        assertThat(text(locked, "code")).isEqualTo("AUTH_TOO_MANY_ATTEMPTS");
    }

    @Test
    void aSuccessfulSignInClearsTheCount() {
        Person person = Person.random();
        client.registered(person);
        for (int i = 0; i < 4; i++) {
            client.login(person.email(), WRONG);
        }
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(200);
        for (int i = 0; i < 4; i++) {
            client.login(person.email(), WRONG);
        }

        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(200);
    }

    @Test
    void guessingTheCurrentPasswordOnPasswordChangeIsThrottledToo() {
        String accessToken =
                client.registered(Person.random()).path("accessToken").asString();
        for (int i = 0; i < 5; i++) {
            assertThat(status(client.changePassword(accessToken, WRONG, "green-bananas-under-rain")))
                    .isEqualTo(422);
        }

        ResponseEntity<JsonNode> locked = client.changePassword(accessToken, PASSWORD, "green-bananas-under-rain");

        assertThat(status(locked)).isEqualTo(429);
        assertThat(text(locked, "code")).isEqualTo("AUTH_TOO_MANY_ATTEMPTS");
    }

    // ----- per-IP limits -----

    @Test
    void oneAddressSigningInTooOftenGetsA429AndOthersDoNot() {
        settings.set(IdentitySettings.LOGIN_PER_IP_PER_MINUTE, 3, Actor.system());
        IdentityTestClient sameAddress = new IdentityTestClient(port, IdentityTestClient.randomAddress());
        for (int i = 0; i < 3; i++) {
            assertThat(status(sameAddress.login("not-an-identifier", WRONG))).isEqualTo(401);
        }

        ResponseEntity<JsonNode> limited = sameAddress.login("not-an-identifier", WRONG);

        assertThat(status(limited)).isEqualTo(429);
        assertThat(text(limited, "code")).isEqualTo("RATE_LIMITED");
        assertThat(limited.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotNull();
        assertThat(status(new IdentityTestClient(port).login("not-an-identifier", WRONG)))
                .isEqualTo(401);
    }

    // ----- my sessions -----

    @Test
    void iSeeEachOfMyDevicesAndCanSignOneOut() {
        Person person = Person.random();
        JsonNode phone = client.registered(person);
        JsonNode laptop = client.login(person.email(), PASSWORD).getBody();

        ResponseEntity<JsonNode> listed = client.get(SESSIONS, accessToken(laptop));

        assertThat(status(listed)).isEqualTo(200);
        assertThat(listed.getBody().size()).isEqualTo(2);
        JsonNode newest = listed.getBody().get(0);
        assertThat(newest.path("id").asString())
                .isEqualTo(familyOf(laptop.path("refreshToken").asString()));
        assertThat(newest.path("startedAt").asString()).isNotEmpty();
        assertThat(newest.path("expiresAt").asString()).isNotEmpty();

        String phoneSession = familyOf(phone.path("refreshToken").asString());
        assertThat(status(client.delete(SESSIONS + "/" + phoneSession, accessToken(laptop))))
                .isEqualTo(204);

        assertThat(status(client.refresh(phone.path("refreshToken").asString())))
                .isEqualTo(401);
        assertThat(status(client.refresh(laptop.path("refreshToken").asString())))
                .isEqualTo(200);
    }

    @Test
    void someoneElsesSessionLooksLikeAnUnknownOne() {
        JsonNode mine = client.registered(Person.random());
        JsonNode theirs = client.registered(Person.random());
        String theirSession = familyOf(theirs.path("refreshToken").asString());

        ResponseEntity<JsonNode> stranger = client.delete(SESSIONS + "/" + theirSession, accessToken(mine));
        ResponseEntity<JsonNode> unknown = client.delete(SESSIONS + "/" + UUID.randomUUID(), accessToken(mine));

        assertThat(status(stranger)).isEqualTo(404);
        assertThat(text(stranger, "code")).isEqualTo("SESSION_NOT_FOUND");
        assertThat(status(unknown)).isEqualTo(404);
        assertThat(status(client.refresh(theirs.path("refreshToken").asString())))
                .isEqualTo(200);
    }

    @Test
    void sessionsNeedASignedInUser() {
        assertThat(status(client.get(SESSIONS, null))).isEqualTo(401);
        assertThat(status(client.delete(SESSIONS, null))).isEqualTo(401);
    }

    @Test
    void logOutEverywhereEndsEverySessionAndTheLiveAccessTokens() throws InterruptedException {
        Person person = Person.random();
        JsonNode phone = client.registered(person);
        JsonNode laptop = client.login(person.email(), PASSWORD).getBody();
        // The cut-off has second precision; a token from the same second would still pass.
        Thread.sleep(1_100);

        assertThat(status(client.delete(SESSIONS, accessToken(laptop)))).isEqualTo(204);

        assertThat(status(client.refresh(phone.path("refreshToken").asString())))
                .isEqualTo(401);
        assertThat(status(client.refresh(laptop.path("refreshToken").asString())))
                .isEqualTo(401);
        assertThat(status(client.me(accessToken(phone)))).isEqualTo(401);
        assertThat(status(client.me(accessToken(laptop)))).isEqualTo(401);
        assertThat(status(client.login(person.email(), PASSWORD))).isEqualTo(200);
    }

    @Test
    void signingInBeyondTheCapSignsOutTheLeastRecentlyUsedDevice() {
        settings.set(IdentitySettings.MAX_SESSIONS_PER_USER, 3, Actor.system());
        Person person = Person.random();
        String first = client.registered(person).path("refreshToken").asString();
        String second = client.login(person.email(), PASSWORD)
                .getBody()
                .path("refreshToken")
                .asString();
        // The first device is used again, so the second is now the least recently used.
        first = text(client.refresh(first), "refreshToken");
        client.login(person.email(), PASSWORD);

        JsonNode fourth = client.login(person.email(), PASSWORD).getBody();

        assertThat(status(client.refresh(second))).isEqualTo(401);
        assertThat(status(client.refresh(first))).isEqualTo(200);
        assertThat(client.get(SESSIONS, accessToken(fourth)).getBody().size()).isEqualTo(3);
        assertThat(jdbc.sql(
                                "SELECT count(*) FROM refresh_token WHERE revoked_reason = 'SESSION_LIMIT' AND family_id = ?")
                        .param(UUID.fromString(familyOf(second)))
                        .query(Integer.class)
                        .single())
                .isPositive();
    }

    // ----- payment-retry records belong to real accounts -----

    @Test
    void anIdempotencyRecordNeedsARealAccount() {
        assertThatThrownBy(() -> jdbc.sql("""
                                INSERT INTO idempotency_key (user_id, scope, idem_key, request_hash, created_at, expires_at)
                                VALUES (?, 'test', 'k', repeat('0', 64), now(), now() + interval '1 hour')""").param(UUID.randomUUID()).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_idempotency_key_user");
    }

    // ----- helpers -----

    private static String accessToken(JsonNode session) {
        return session.path("accessToken").asString();
    }

    private String familyOf(String refreshToken) {
        return jdbc.sql("SELECT family_id FROM refresh_token WHERE token_hash = ?")
                .param(TokenHasher.hash(refreshToken))
                .query(UUID.class)
                .single()
                .toString();
    }

    private int auditCount(String action, String hash) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = ? AND target_id = ?")
                .params(action, hash.substring(0, 16))
                .query(Integer.class)
                .single();
    }
}
