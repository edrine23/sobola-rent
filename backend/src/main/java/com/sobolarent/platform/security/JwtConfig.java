package com.sobolarent.platform.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Signs and checks access tokens with HMAC-SHA256 (HS256). Every configured key is known to the
 * checker by its key id ({@code kid}), and each token's header names the key that signed it, so
 * keys can be rotated without signing anybody out.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecurityProperties.class)
class JwtConfig {

    /** Tolerated difference between server clocks when checking expiry. */
    static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    @Bean
    JwtEncoder jwtEncoder(SecurityProperties properties) {
        return encoder(properties.jwt());
    }

    @Bean
    JwtDecoder jwtDecoder(SecurityProperties properties, Clock clock) {
        return decoder(properties.jwt(), clock);
    }

    // Static, so unit tests can build exactly the production encoder and decoder without Spring.
    static JwtEncoder encoder(SecurityProperties.Jwt jwt) {
        return new NimbusJwtEncoder(jwkSource(jwt));
    }

    static JwtDecoder decoder(SecurityProperties.Jwt jwt, Clock clock) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.HS256, jwkSource(jwt)));
        // Claims are checked by Spring below, with our Clock, not by Nimbus' default checker.
        processor.setJWTClaimsSetVerifier((claims, context) -> {});
        JwtTimestampValidator timestamps = new JwtTimestampValidator(CLOCK_SKEW);
        timestamps.setClock(clock);
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                timestamps, new JwtIssuerValidator(jwt.issuer()), requiredClaims()));
        return decoder;
    }

    private static JWKSource<SecurityContext> jwkSource(SecurityProperties.Jwt jwt) {
        List<JWK> keys = jwt.keys().stream()
                .<JWK>map(key -> new OctetSequenceKey.Builder(key.secretBytes())
                        .keyID(key.id())
                        .algorithm(JWSAlgorithm.HS256)
                        .keyUse(KeyUse.SIGNATURE)
                        .build())
                .toList();
        return new ImmutableJWKSet<>(new JWKSet(keys));
    }

    /** Our tokens always carry these; a token without them was not issued by us. */
    private static OAuth2TokenValidator<Jwt> requiredClaims() {
        return jwt -> {
            boolean subjectIsUuid;
            try {
                subjectIsUuid = jwt.getSubject() != null && UUID.fromString(jwt.getSubject()) != null;
            } catch (IllegalArgumentException ex) {
                subjectIsUuid = false;
            }
            if (subjectIsUuid && jwt.getId() != null && jwt.getIssuedAt() != null && jwt.getExpiresAt() != null) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "The token is missing required claims", null));
        };
    }
}
