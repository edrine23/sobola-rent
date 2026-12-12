package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.refreshCookie;
import static com.sobolarent.identity.IdentityTestClient.text;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Refresh rotation, reuse detection, sign-out, session lifetimes and the web cookie. */
class SessionsIntegrationTest extends AbstractIntegrationTest {

    private static final String WEB_ORIGIN = "https://app.example.test"; // application-test.yaml

    @LocalServerPort
    int port;

    private IdentityTestClient client;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    // ----- rotation -----

    @Test
    void refreshingRotatesTheTokenAndKeepsTheSession() {
        String first = client.registered(Person.random()).path("refreshToken").asString();

        ResponseEntity<JsonNode> refreshed = client.refresh(first);
        String second = text(refreshed, "refreshToken");

        assertThat(status(refreshed)).isEqualTo(200);
        assertThat(second).isNotEqualTo(first);
        assertThat(familyOf(second)).isEqualTo(familyOf(first));
        assertThat(status(client.me(text(refreshed, "accessToken")))).isEqualTo(200);
        assertThat(status(client.refresh(second))).isEqualTo(200);
    }

    @Test
    void aJustRotatedTokenIsStillAcceptedDuringTheGracePeriod() {
        String first = client.registered(Person.random()).path("refreshToken").asString();
        client.refresh(first);

        // The app retried because the first answer was lost on a flaky network.
        assertThat(status(client.refresh(first))).isEqualTo(200);
        assertThat(revokedReasons(familyOf(first))).isEmpty();
    }

    @Test
    void reusingAnOldTokenAfterTheGracePeriodEndsTheWholeSession() {
        String stolenCopy =
                client.registered(Person.random()).path("refreshToken").asString();
        String current = text(client.refresh(stolenCopy), "refreshToken");
        // Pretend the rotation happened five minutes ago, well past the 30 s grace period.
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.refresh_token SET rotated_at = rotated_at - interval '5 minutes' WHERE token_hash = ?",
                        TokenHasher.hash(stolenCopy));

        ResponseEntity<JsonNode> reuse = client.refresh(stolenCopy);

        assertThat(status(reuse)).isEqualTo(401);
        assertThat(text(reuse, "code")).isEqualTo("AUTH_REFRESH_TOKEN_INVALID");
        // The owner's newer token dies with it: we cannot tell who is the thief.
        assertThat(status(client.refresh(current))).isEqualTo(401);
        UUID family = familyOf(stolenCopy);
        assertThat(revokedReasons(family)).containsOnly("REUSE_DETECTED");
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT count(*) FROM sobola_rent.audit_log WHERE action = 'auth.refresh_token_reused' AND target_id = ?",
                                Integer.class,
                                family.toString()))
                .isEqualTo(1);
    }

    @Test
    void twoSimultaneousRefreshesWithTheSameTokenBothSucceed() throws Exception {
        String token = client.registered(Person.random()).path("refreshToken").asString();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> calls =
                    List.of(() -> status(client.refresh(token)), () -> status(client.refresh(token)));
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(calls)) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(revokedReasons(familyOf(token))).isEmpty();
    }

    @Test
    void garbageMissingAndExpiredTokensAreRefused() {
        assertThat(status(client.refresh("not-a-real-token"))).isEqualTo(401);
        assertThat(text(client.post("/api/v1/auth/refresh", null, "{}"), "code"))
                .isEqualTo("AUTH_REFRESH_TOKEN_INVALID");

        String token = client.registered(Person.random()).path("refreshToken").asString();
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.refresh_token SET session_started_at = now() - interval '8 days', issued_at = now() - interval '8 days', expires_at = now() - interval '1 second' WHERE token_hash = ?",
                        TokenHasher.hash(token));
        assertThat(status(client.refresh(token))).isEqualTo(401);
    }

    @Test
    void anExpiredAccessTokenStillAttachedDoesNotBlockRefreshOrSignUp() {
        String refreshToken =
                client.registered(Person.random()).path("refreshToken").asString();
        String staleAccessToken = "eyJhbGciOiJIUzI1NiJ9.expired.token";

        ResponseEntity<JsonNode> refreshed = client.post(
                "/api/v1/auth/refresh", staleAccessToken, "{\"refreshToken\":\"%s\"}".formatted(refreshToken));
        Person person = Person.random();
        ResponseEntity<JsonNode> signUp = client.post("/api/v1/auth/register", staleAccessToken, """
                {"firstName":"%s","lastName":"%s","email":"%s","phone":"%s","password":"%s"}""".formatted(
                        person.firstName(), person.lastName(), person.email(), person.phone(), PASSWORD));

        assertThat(status(refreshed)).isEqualTo(200);
        assertThat(status(signUp)).isEqualTo(201);
        // A protected endpoint still refuses the stale token.
        assertThat(status(client.me(staleAccessToken))).isEqualTo(401);
    }

    // ----- sign-out -----

    @Test
    void signingOutEndsTheSessionAndIsSafeToRepeat() {
        String token = client.registered(Person.random()).path("refreshToken").asString();

        assertThat(status(client.logout(token))).isEqualTo(204);
        assertThat(status(client.refresh(token))).isEqualTo(401);
        assertThat(status(client.logout(token))).isEqualTo(204);
        assertThat(status(client.logout("never-existed"))).isEqualTo(204);
        assertThat(revokedReasons(familyOf(token))).containsOnly("LOGOUT");
    }

    // ----- lifetimes: members 7 days unused, 30 days at most -----

    @Test
    void aMembersRefreshTokenLastsSevenDays() {
        JsonNode session = client.registered(Person.random());

        Instant expires = Instant.parse(session.path("refreshTokenExpiresAt").asString());

        assertThat(Duration.between(Instant.now(), expires))
                .isBetween(Duration.ofDays(7).minusMinutes(1), Duration.ofDays(7));
    }

    @Test
    void noRefreshOutlivesThirtyDaysFromSignIn() {
        String token = client.registered(Person.random()).path("refreshToken").asString();
        // The session began 29 days ago and was used every day since.
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.refresh_token SET session_started_at = now() - interval '29 days', "
                                + "issued_at = now() - interval '1 hour' WHERE token_hash = ?",
                        TokenHasher.hash(token));

        ResponseEntity<JsonNode> refreshed = client.refresh(token);

        Instant expires = Instant.parse(text(refreshed, "refreshTokenExpiresAt"));
        assertThat(Duration.between(Instant.now(), expires)).isBetween(Duration.ofHours(23), Duration.ofDays(1));
    }

    // ----- the web app: HttpOnly cookie and the Origin check -----

    private String webLoginCookie() {
        Person person = Person.random();
        client.registered(person);
        ResponseEntity<JsonNode> login = client.webPost(
                "/api/v1/auth/login",
                null,
                null,
                "{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(person.email(), PASSWORD));
        assertThat(status(login)).isEqualTo(200);
        return refreshCookie(login);
    }

    @Test
    void theWebAppGetsTheRefreshTokenAsAHardenedCookieNotInTheBody() {
        Person person = Person.random();
        client.registered(person);

        ResponseEntity<JsonNode> login = client.webPost(
                "/api/v1/auth/login",
                null,
                null,
                "{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(person.email(), PASSWORD));

        assertThat(login.getBody().has("refreshToken")).isFalse();
        assertThat(text(login, "accessToken")).isNotBlank();
        assertThat(login.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
                .contains("__Secure-sobola_rt=", "HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth");

        ResponseEntity<JsonNode> refreshed =
                client.webPost("/api/v1/auth/refresh", WEB_ORIGIN, refreshCookie(login), null);
        assertThat(status(refreshed)).isEqualTo(200);
        assertThat(refreshed.getBody().has("refreshToken")).isFalse();
        assertThat(refreshCookie(refreshed)).isNotNull().isNotEqualTo(refreshCookie(login));
    }

    @Test
    void cookieRefreshesWithoutOurOriginAreRefused() {
        String cookie = webLoginCookie();

        ResponseEntity<JsonNode> noOrigin = client.webPost("/api/v1/auth/refresh", null, cookie, null);
        ResponseEntity<JsonNode> otherOrigin =
                client.webPost("/api/v1/auth/refresh", "https://evil.example", cookie, null);

        assertThat(status(noOrigin)).isEqualTo(403);
        assertThat(text(noOrigin, "code")).isEqualTo("ORIGIN_NOT_ALLOWED");
        // A foreign origin is already stopped by CORS, before our code runs.
        assertThat(status(otherOrigin)).isEqualTo(403);
    }

    @Test
    void webSignOutClearsTheCookie() {
        String cookie = webLoginCookie();

        ResponseEntity<JsonNode> logout = client.webPost("/api/v1/auth/logout", WEB_ORIGIN, cookie, null);

        assertThat(status(logout)).isEqualTo(204);
        assertThat(logout.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        assertThat(status(client.webPost("/api/v1/auth/refresh", WEB_ORIGIN, cookie, null)))
                .isEqualTo(401);
    }

    // ----- helpers -----

    private UUID familyOf(String rawToken) {
        return ownerJdbc()
                .queryForObject(
                        "SELECT family_id FROM sobola_rent.refresh_token WHERE token_hash = ?",
                        UUID.class,
                        TokenHasher.hash(rawToken));
    }

    private List<String> revokedReasons(UUID family) {
        return ownerJdbc()
                .queryForList(
                        "SELECT DISTINCT revoked_reason FROM sobola_rent.refresh_token "
                                + "WHERE family_id = ? AND revoked_reason IS NOT NULL",
                        String.class,
                        family);
    }
}
