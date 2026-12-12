package com.sobolarent.platform.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * The whole HTTP security policy:
 *
 * <ul>
 *   <li>stateless: no server session, no login cookie; a bearer access token on each request;
 *   <li>declared {@link PublicEndpoints} are open; everything else needs a valid token;
 *   <li>fine-grained checks are {@code @PreAuthorize} permissions on each endpoint (enforced at
 *       start-up by {@link EndpointSecurityVerifier}) plus ownership and {@link StaffHierarchy}
 *       checks inside use cases;
 *   <li>every failure is an RFC 9457 problem response (401 {@code UNAUTHENTICATED}, 403 {@code
 *       FORBIDDEN}), produced by {@code GlobalExceptionHandler} like every other error.
 * </ul>
 *
 * CSRF protection is off because no endpoint authenticates with a cookie. The one planned exception
 * (the web refresh-token cookie, M3) gets its own Origin check in the identity module.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    /**
     * Actuator endpoints get their own, simpler chain, checked first. Health probes and info are
     * open; every other actuator endpoint is refused, even to signed-in users. In production they
     * live on the internal port 8081, which Caddy never forwards.
     */
    @Bean
    @Order(1)
    SecurityFilterChain managementSecurity(HttpSecurity http, SecurityErrorHandlers errors) throws Exception {
        return stateless(http.securityMatcher(EndpointRequest.toAnyEndpoint()), errors)
                .authorizeHttpRequests(auth -> auth.requestMatchers(EndpointRequest.to("health", "info"))
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain apiSecurity(
            HttpSecurity http,
            List<PublicEndpoints> publicEndpoints,
            JwtToAuthenticatedUserConverter tokenConverter,
            SecurityErrorHandlers errors)
            throws Exception {
        return stateless(http, errors)
                .cors(Customizer.withDefaults())
                .headers(headers -> headers.frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(auth -> {
                    publicEndpoints.stream()
                            .flatMap(group -> group.endpoints().stream())
                            .forEach(endpoint -> {
                                if (endpoint.method() == null) {
                                    auth.requestMatchers(endpoint.pattern()).permitAll();
                                } else {
                                    auth.requestMatchers(endpoint.method(), endpoint.pattern())
                                            .permitAll();
                                }
                            });
                    auth.anyRequest().authenticated();
                })
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.jwtAuthenticationConverter(tokenConverter))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .build();
    }

    private static HttpSecurity stateless(HttpSecurity http, SecurityErrorHandlers errors) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                .exceptionHandling(exceptions ->
                        exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors));
    }

    /** Endpoints the platform itself exposes without a token. */
    @Bean
    PublicEndpoints platformPublicEndpoints() {
        return PublicEndpoints.of(
                // Error dispatches must not be re-authenticated, or every error becomes a 401.
                PublicEndpoints.Endpoint.any("/error"),
                // API docs (switched off entirely in the prod profile).
                PublicEndpoints.Endpoint.get("/v3/api-docs"),
                PublicEndpoints.Endpoint.get("/v3/api-docs/**"),
                PublicEndpoints.Endpoint.get("/swagger-ui.html"),
                PublicEndpoints.Endpoint.get("/swagger-ui/**"));
    }

    @Bean
    SecurityErrorHandlers securityErrorHandlers(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        return new SecurityErrorHandlers(resolver);
    }

    /**
     * Failures inside the security filters (missing or bad token, access denied by a URL rule)
     * happen before any controller runs, so {@code @RestControllerAdvice} never sees them. This
     * hands them to Spring MVC's exception resolver, which routes them to {@code
     * GlobalExceptionHandler}: a 401 from a filter has exactly the same shape as any other error.
     */
    record SecurityErrorHandlers(HandlerExceptionResolver resolver)
            implements AuthenticationEntryPoint, AccessDeniedHandler {

        @Override
        public void commence(
                HttpServletRequest request,
                HttpServletResponse response,
                org.springframework.security.core.AuthenticationException exception)
                throws java.io.IOException {
            resolve(request, response, exception, HttpServletResponse.SC_UNAUTHORIZED);
        }

        @Override
        public void handle(
                HttpServletRequest request,
                HttpServletResponse response,
                org.springframework.security.access.AccessDeniedException exception)
                throws java.io.IOException {
            resolve(request, response, exception, HttpServletResponse.SC_FORBIDDEN);
        }

        private void resolve(HttpServletRequest request, HttpServletResponse response, Exception ex, int fallback)
                throws java.io.IOException {
            if (resolver.resolveException(request, response, null, ex) == null && !response.isCommitted()) {
                response.sendError(fallback); // should not happen; never leave the response empty
            }
        }
    }
}
