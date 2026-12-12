package com.sobolarent.platform.security;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Endpoints anyone may call without a token. Everything else needs a valid token, and every one of
 * our endpoints must also carry {@code @PreAuthorize} unless it is listed here (checked at start-up
 * by {@link EndpointSecurityVerifier}).
 *
 * <p>Each module declares its own public endpoints as a bean, so {@code SecurityConfig} never
 * changes when a module is added:
 *
 * <pre>
 * &#64;Bean
 * PublicEndpoints identityPublicEndpoints() {
 *     return PublicEndpoints.of(
 *             PublicEndpoints.Endpoint.post("/api/v1/auth/login"),
 *             PublicEndpoints.Endpoint.post("/api/v1/auth/refresh"));
 * }
 * </pre>
 */
public record PublicEndpoints(List<Endpoint> endpoints) {

    public PublicEndpoints {
        endpoints = List.copyOf(endpoints);
    }

    public static PublicEndpoints of(Endpoint... endpoints) {
        return new PublicEndpoints(Arrays.asList(endpoints));
    }

    /** @param method null means every HTTP method */
    public record Endpoint(HttpMethod method, String pattern) {

        public Endpoint {
            Objects.requireNonNull(pattern, "pattern");
            if (!pattern.startsWith("/")) {
                throw new IllegalArgumentException("Endpoint pattern must start with '/': " + pattern);
            }
            PathPatternParser.defaultInstance.parse(pattern); // fail fast on an invalid pattern
        }

        public static Endpoint get(String pattern) {
            return new Endpoint(HttpMethod.GET, pattern);
        }

        public static Endpoint post(String pattern) {
            return new Endpoint(HttpMethod.POST, pattern);
        }

        public static Endpoint any(String pattern) {
            return new Endpoint(null, pattern);
        }

        PathPattern parsed() {
            return PathPatternParser.defaultInstance.parse(pattern);
        }

        public boolean matches(String method, org.springframework.http.server.PathContainer path) {
            return (this.method == null || this.method.matches(method)) && parsed().matches(path);
        }
    }
}
