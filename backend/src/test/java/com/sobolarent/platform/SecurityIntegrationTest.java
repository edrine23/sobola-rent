package com.sobolarent.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.legal.application.PendingAcceptances;
import com.sobolarent.platform.security.AccessTokenIssuer;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.AuthenticatedUserLoader;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.security.PasswordChangeExemptions;
import com.sobolarent.platform.security.Permissions;
import com.sobolarent.platform.security.PublicEndpoints;
import com.sobolarent.platform.security.StaffHierarchy;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** The whole security chain against the running app: tokens, permissions, the password gate. */
class SecurityIntegrationTest extends AbstractIntegrationTest {

    static final String PROTECTED = "/api/v1/security-test/settings";
    static final String EXEMPT = "/api/v1/security-test/me";
    static final String PUBLIC = "/api/v1/security-test/public";

    /** Stands in for the identity module (M3), which will load real accounts. */
    static final Map<UUID, AuthenticatedUser> USERS = new ConcurrentHashMap<>();

    @TestConfiguration
    static class TestBeans {

        /** Primary: replaces the identity module's real loader for these tests. */
        @Bean
        @Primary
        AuthenticatedUserLoader testUsers() {
            return id -> Optional.ofNullable(USERS.get(id));
        }

        @Bean
        PublicEndpoints testPublicEndpoints() {
            return PublicEndpoints.of(PublicEndpoints.Endpoint.get(PUBLIC));
        }

        @Bean
        PasswordChangeExemptions testExemptions() {
            return PasswordChangeExemptions.of(PublicEndpoints.Endpoint.get(EXEMPT));
        }

        @Bean
        TestController securityTestController(CurrentUser currentUser) {
            return new TestController(currentUser);
        }
    }

    @RestController
    static class TestController {
        private final CurrentUser currentUser;

        TestController(CurrentUser currentUser) {
            this.currentUser = currentUser;
        }

        @GetMapping(PROTECTED)
        @PreAuthorize("hasAuthority('settings:read')")
        String settings() {
            return "settings for " + currentUser.require().id();
        }

        @GetMapping(EXEMPT)
        @PreAuthorize("hasAuthority('settings:read')")
        String me() {
            return currentUser.require().id().toString();
        }

        @GetMapping(PUBLIC)
        String open() {
            return "hello";
        }
    }

    @LocalServerPort
    int port;

    /**
     * Stands in for the legal module (M8), as {@link #USERS} stands in for identity. These synthetic
     * users never signed up, so they accepted no terms and the terms gate would stop them before the
     * checks this test is about; a real member always accepts at sign-up. The mock answers "nothing
     * pending". The gate itself is tested in {@code LegalIntegrationTest}.
     */
    @MockitoBean
    PendingAcceptances pendingAcceptances;

    @Autowired
    AccessTokenIssuer tokens;

    @Autowired
    JwtEncoder encoder;

    private RestClient http() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    private static UUID user(Set<String> permissions, boolean active, boolean mustChangePassword, Instant cutOff) {
        UUID id = UUID.randomUUID(); // a fresh id per test: the 60 s user cache never mixes tests
        USERS.put(
                id,
                new AuthenticatedUser(
                        id, active, Set.of(), permissions, StaffHierarchy.NOT_STAFF, mustChangePassword, cutOff));
        return id;
    }

    private static UUID user(Set<String> permissions) {
        return user(permissions, true, false, null);
    }

    private ResponseEntity<JsonNode> get(String path, String token) {
        return http().get()
                .uri(path)
                .headers(headers -> {
                    if (token != null) {
                        headers.setBearerAuth(token);
                    }
                })
                .retrieve()
                .toEntity(JsonNode.class);
    }

    private static void assertProblem(ResponseEntity<JsonNode> response, HttpStatus status, String code) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).hasToString("application/problem+json");
        assertThat(response.getBody().path("code").asString()).isEqualTo(code);
        assertThat(response.getBody().path("traceId").asString()).isNotBlank();
    }

    @Test
    void aValidTokenWithThePermissionGetsThrough() {
        UUID id = user(Set.of(Permissions.SETTINGS_READ));

        ResponseEntity<String> response = http().get()
                .uri(PROTECTED)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(id).value())
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("settings for " + id);
    }

    @Test
    void noTokenGives401() {
        ResponseEntity<JsonNode> response = get(PROTECTED, null);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
    }

    @Test
    void aMalformedOrForgedTokenGives401() {
        assertProblem(get(PROTECTED, "not-a-token"), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");

        String valid = tokens.issue(user(Set.of(Permissions.SETTINGS_READ))).value();
        String tampered = valid.substring(0, valid.length() - 4) + "AAAA";
        assertProblem(get(PROTECTED, tampered), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
    }

    @Test
    void anExpiredTokenGives401() {
        UUID id = user(Set.of(Permissions.SETTINGS_READ));
        Instant issued = Instant.now().minusSeconds(3600);
        String expired = encoder.encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build(),
                        JwtClaimsSet.builder()
                                .issuer("sobola-rent")
                                .subject(id.toString())
                                .id(UUID.randomUUID().toString())
                                .issuedAt(issued)
                                .expiresAt(issued.plusSeconds(900))
                                .build()))
                .getTokenValue();

        assertProblem(get(PROTECTED, expired), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
    }

    @Test
    void anUnknownInactiveOrCutOffAccountGives401() {
        String unknown = tokens.issue(UUID.randomUUID()).value();
        String suspended = tokens.issue(user(Set.of(Permissions.SETTINGS_READ), false, false, null))
                .value();
        String loggedOutEverywhere = tokens.issue(user(
                        Set.of(Permissions.SETTINGS_READ),
                        true,
                        false,
                        Instant.now().plusSeconds(60)))
                .value();

        assertProblem(get(PROTECTED, unknown), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
        assertProblem(get(PROTECTED, suspended), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
        assertProblem(get(PROTECTED, loggedOutEverywhere), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
    }

    @Test
    void aMissingPermissionGives403() {
        String token = tokens.issue(user(Set.of(Permissions.AUDIT_READ))).value();

        assertProblem(get(PROTECTED, token), HttpStatus.FORBIDDEN, "FORBIDDEN");
    }

    @Test
    void aForcedPasswordChangeBlocksAllButTheExemptEndpoints() {
        UUID id = user(Set.of(Permissions.SETTINGS_READ), true, true, null);
        String token = tokens.issue(id).value();

        assertProblem(get(PROTECTED, token), HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED");
        assertThat(http().get()
                        .uri(EXEMPT)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .retrieve()
                        .toEntity(String.class)
                        .getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void declaredPublicEndpointsAndHealthNeedNoToken() {
        assertThat(http().get().uri(PUBLIC).retrieve().toEntity(String.class).getBody())
                .isEqualTo("hello");
        assertThat(http().get()
                        .uri("/actuator/health")
                        .retrieve()
                        .toEntity(String.class)
                        .getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void anUnknownPathWithATokenGives404InTheProblemFormat() {
        String token = tokens.issue(user(Set.of())).value();

        assertProblem(get("/api/v1/does-not-exist", token), HttpStatus.NOT_FOUND, "NOT_FOUND");
    }
}
