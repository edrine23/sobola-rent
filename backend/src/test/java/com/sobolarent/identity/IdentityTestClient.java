package com.sobolarent.identity;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Small HTTP helpers so the identity tests read like the flows they check. */
public final class IdentityTestClient {

    public static final String PASSWORD = "purple-tractor-eats-mangoes";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;

    public IdentityTestClient(int port) {
        this(port, randomAddress());
    }

    /**
     * Every client looks like its own phone on its own network: the per-IP limits (30 sign-ups an
     * hour) would otherwise count the whole suite against 127.0.0.1. Tests run with
     * {@code forward-headers-strategy: native}, like production behind Caddy.
     */
    public IdentityTestClient(int port, String clientAddress) {
        this.http = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("X-Forwarded-For", clientAddress)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    /** A random documentation-range-like private address (10.x.y.z). */
    public static String randomAddress() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "10." + random.nextInt(256) + "." + random.nextInt(256) + "." + random.nextInt(1, 255);
    }

    /** A new person each call: unique email and Ugandan phone, typed the way people type them. */
    public record Person(String firstName, String lastName, String email, String phone) {

        /** One counter per test JVM, so two people never share a number. */
        private static final AtomicLong NEXT_PHONE =
                new AtomicLong(ThreadLocalRandom.current().nextLong(50_000_000L));

        public static Person random() {
            long suffix = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L);
            return new Person(
                    "Jane",
                    "Akello",
                    "jane." + suffix + "@example.com",
                    "07" + String.format("%08d", NEXT_PHONE.getAndIncrement() % 100_000_000L));
        }
    }

    /** Signs up with the Terms of Service and Privacy Notice versions in force, as an app would. */
    public ResponseEntity<JsonNode> register(Person person, String password) {
        return post("/api/v1/auth/register", null, registration(person, password));
    }

    /** The sign-up body, accepting the versions in force. */
    public String registration(Person person, String password) {
        return registration(person, password, currentVersion("terms-of-service"), currentVersion("privacy-notice"));
    }

    public static String registration(Person person, String password, int termsVersion, int privacyVersion) {
        return """
                {"firstName":"%s","lastName":"%s","email":"%s","phone":"%s","password":"%s",\
                "termsVersion":%d,"privacyVersion":%d}""".formatted(
                        person.firstName(),
                        person.lastName(),
                        person.email(),
                        person.phone(),
                        password,
                        termsVersion,
                        privacyVersion);
    }

    /** The version in force of a legal document (public), such as {@code terms-of-service}. */
    public int currentVersion(String slug) {
        ResponseEntity<JsonNode> current = get("/api/v1/legal/" + slug + "/current", null);
        if (current.getStatusCode().value() != 200) {
            throw new IllegalStateException("No " + slug + " in force: " + current.getBody());
        }
        return current.getBody().path("version").asInt();
    }

    /** Signs a new person up and returns the session. */
    public JsonNode registered(Person person) {
        ResponseEntity<JsonNode> response = register(person, PASSWORD);
        if (response.getStatusCode().value() != 201) {
            throw new IllegalStateException("Sign-up failed: " + response.getBody());
        }
        return response.getBody();
    }

    public ResponseEntity<JsonNode> login(String identifier, String password) {
        return post("/api/v1/auth/login", null, """
                {"identifier":"%s","password":"%s"}""".formatted(identifier, password));
    }

    public ResponseEntity<JsonNode> refresh(String refreshToken) {
        return post("/api/v1/auth/refresh", null, "{\"refreshToken\":\"%s\"}".formatted(refreshToken));
    }

    public ResponseEntity<JsonNode> logout(String refreshToken) {
        return post("/api/v1/auth/logout", null, "{\"refreshToken\":\"%s\"}".formatted(refreshToken));
    }

    public ResponseEntity<JsonNode> me(String accessToken) {
        return http.get()
                .uri("/api/v1/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .toEntity(JsonNode.class);
    }

    public ResponseEntity<JsonNode> changePassword(String accessToken, String current, String next) {
        return post("/api/v1/me/password", accessToken, """
                {"currentPassword":"%s","newPassword":"%s"}""".formatted(current, next));
    }

    public ResponseEntity<JsonNode> get(String path, String accessToken) {
        return http.get()
                .uri(path)
                .headers(headers -> {
                    if (accessToken != null) {
                        headers.setBearerAuth(accessToken);
                    }
                })
                .retrieve()
                .toEntity(JsonNode.class);
    }

    public ResponseEntity<JsonNode> delete(String path, String accessToken) {
        return http.delete()
                .uri(path)
                .headers(headers -> {
                    if (accessToken != null) {
                        headers.setBearerAuth(accessToken);
                    }
                })
                .retrieve()
                .toEntity(JsonNode.class);
    }

    /** PUT JSON. */
    public ResponseEntity<JsonNode> put(String path, String accessToken, String json) {
        return http.put()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (accessToken != null) {
                        headers.setBearerAuth(accessToken);
                    }
                })
                .body(json)
                .retrieve()
                .toEntity(JsonNode.class);
    }

    /** DELETE with a JSON body (staff actions carry a reason). */
    public ResponseEntity<JsonNode> delete(String path, String accessToken, String json) {
        return http.method(org.springframework.http.HttpMethod.DELETE)
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (accessToken != null) {
                        headers.setBearerAuth(accessToken);
                    }
                })
                .body(json)
                .retrieve()
                .toEntity(JsonNode.class);
    }

    /** POST JSON; {@code accessToken} may be null for public endpoints. */
    public ResponseEntity<JsonNode> post(String path, String accessToken, String json) {
        return http.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (accessToken != null) {
                        headers.setBearerAuth(accessToken);
                    }
                })
                .body(json)
                .retrieve()
                .toEntity(JsonNode.class);
    }

    /** A web-app call: the platform header, our origin (or none), and the refresh cookie (or none). */
    public ResponseEntity<JsonNode> webPost(String path, String origin, String cookie, String json) {
        ResponseEntity<String> raw = http.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Client-Platform", "WEB")
                .headers(headers -> {
                    if (origin != null) {
                        headers.set(HttpHeaders.ORIGIN, origin);
                    }
                    if (cookie != null) {
                        headers.set(HttpHeaders.COOKIE, cookie);
                    }
                })
                .body(json == null ? "" : json)
                .retrieve()
                .toEntity(String.class);
        // CORS refusals have a plain-text body; everything else is JSON.
        JsonNode body = raw.getBody() == null || !raw.getBody().startsWith("{") ? null : JSON.readTree(raw.getBody());
        return new ResponseEntity<>(body, raw.getHeaders(), raw.getStatusCode());
    }

    /** The {@code name=value} part of the refresh cookie set by a response, or null. */
    public static String refreshCookie(ResponseEntity<?> response) {
        List<String> cookies = response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE);
        return cookies.stream()
                .filter(c -> c.startsWith("__Secure-sobola_rt="))
                .map(c -> c.substring(0, c.indexOf(';')))
                .findFirst()
                .orElse(null);
    }

    public static String text(ResponseEntity<JsonNode> response, String field) {
        return response.getBody().path(field).asString();
    }
}
