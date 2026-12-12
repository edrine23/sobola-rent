package com.sobolarent.platform.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * M0 placeholder: stateless, health and API docs open, everything else denied. Replaced by the
 * JWT resource-server setup, permissions and EndpointSecurityVerifier in milestone M2.
 *
 * <p>Security errors are raised in filters, before any controller. They are handed to the MVC
 * exception resolvers so {@code GlobalExceptionHandler} answers them in the same problem format
 * (401 {@code UNAUTHENTICATED}, 403 {@code FORBIDDEN}) as every other error.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurity(
            HttpSecurity http, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver)
            throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .cors(Customizer.withDefaults())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(
                                (request, response, ex) -> resolver.resolveException(request, response, null, ex))
                        .accessDeniedHandler(
                                (request, response, ex) -> resolver.resolveException(request, response, null, ex)))
                .authorizeHttpRequests(auth -> auth.requestMatchers(
                                "/actuator/health/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .build();
    }
}
