package com.sobolarent.platform.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;

/**
 * The rules {@link EndpointSecurityVerifier} enforces, as a plain function so they are easy to
 * test:
 *
 * <ol>
 *   <li>Every endpoint carries {@code @PreAuthorize} or is fully covered by a {@link PublicEndpoints}
 *       declaration. (The old system had two moderation endpoints with neither.)
 *   <li>{@code @PreAuthorize} checks permissions only: no {@code hasRole}/{@code hasAnyRole}, and no
 *       {@code permitAll} (public endpoints are declared in one visible place instead).
 *   <li>Every permission named in {@code hasAuthority}/{@code hasAnyAuthority} is declared in
 *       {@link Permissions}.
 * </ol>
 */
final class EndpointSecurityRules {

    private static final Pattern AUTHORITY_CALL = Pattern.compile("has(?:Any)?Authority\\s*\\(([^)]*)\\)");
    private static final Pattern QUOTED = Pattern.compile("'([^']*)'");
    private static final Pattern FORBIDDEN = Pattern.compile("\\b(hasRole|hasAnyRole|permitAll)\\b");

    /**
     * @param handler readable name for error messages
     * @param methods the HTTP methods the mapping accepts; empty means all of them
     * @param patterns the mapping's URL patterns
     * @param preAuthorize the effective {@code @PreAuthorize} expression, or null when there is none
     */
    record Endpoint(String handler, Set<HttpMethod> methods, Set<String> patterns, String preAuthorize) {}

    private EndpointSecurityRules() {}

    static List<String> violations(
            List<Endpoint> endpoints,
            List<PublicEndpoints.Endpoint> publicEndpoints,
            Predicate<String> knownPermission) {
        List<String> violations = new ArrayList<>();
        for (Endpoint endpoint : endpoints) {
            if (endpoint.preAuthorize() == null) {
                if (!isFullyPublic(endpoint, publicEndpoints)) {
                    violations.add(endpoint.handler() + " has no @PreAuthorize and is not a declared public endpoint");
                }
                continue;
            }
            checkExpression(endpoint, knownPermission, violations);
        }
        return violations;
    }

    private static void checkExpression(Endpoint endpoint, Predicate<String> knownPermission, List<String> violations) {
        String expression = endpoint.preAuthorize();
        Matcher forbidden = FORBIDDEN.matcher(expression);
        if (forbidden.find()) {
            violations.add(endpoint.handler() + " uses " + forbidden.group(1)
                    + "; check permissions with hasAuthority, and declare public endpoints in PublicEndpoints");
        }
        Matcher call = AUTHORITY_CALL.matcher(expression);
        while (call.find()) {
            Matcher quoted = QUOTED.matcher(call.group(1));
            boolean anyLiteral = false;
            while (quoted.find()) {
                anyLiteral = true;
                String permission = quoted.group(1);
                if (!knownPermission.test(permission)) {
                    violations.add(endpoint.handler() + " checks unknown permission '" + permission
                            + "' (declare it in Permissions)");
                }
            }
            if (!anyLiteral) {
                violations.add(endpoint.handler() + " must name permissions as quoted literals in hasAuthority(...)");
            }
        }
    }

    private static boolean isFullyPublic(Endpoint endpoint, List<PublicEndpoints.Endpoint> publicEndpoints) {
        if (endpoint.patterns().isEmpty()) {
            return false;
        }
        for (String pattern : endpoint.patterns()) {
            PathContainer path = PathContainer.parsePath(pattern);
            boolean covered = endpoint.methods().isEmpty()
                    ? publicEndpoints.stream()
                            .anyMatch(p -> p.method() == null && p.parsed().matches(path))
                    : endpoint.methods().stream()
                            .allMatch(method -> publicEndpoints.stream()
                                    .anyMatch(p ->
                                            (p.method() == null || p.method().equals(method))
                                                    && p.parsed().matches(path)));
            if (!covered) {
                return false;
            }
        }
        return true;
    }
}
