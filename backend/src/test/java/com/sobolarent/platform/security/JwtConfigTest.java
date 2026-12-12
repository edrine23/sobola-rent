package com.sobolarent.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.testsupport.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

class JwtConfigTest {

    private static final SecurityProperties.SigningKey OLD = new SecurityProperties.SigningKey("k1", "a".repeat(40));
    private static final SecurityProperties.SigningKey NEW = new SecurityProperties.SigningKey("k2", "b".repeat(40));

    private final MutableClock clock = MutableClock.at("2026-06-01T08:00:00Z");

    private static SecurityProperties.Jwt jwt(String active, SecurityProperties.SigningKey... keys) {
        return new SecurityProperties.Jwt("sobola-rent", Duration.ofMinutes(15), active, List.of(keys));
    }

    private AccessTokenIssuer issuer(SecurityProperties.Jwt jwt) {
        return new AccessTokenIssuer(
                JwtConfig.encoder(jwt),
                new SecurityProperties(jwt, null),
                new BusinessClock(clock, ZoneId.of("Africa/Kampala")));
    }

    @Test
    void anIssuedTokenIsAcceptedAndNamesItsUser() {
        SecurityProperties.Jwt config = jwt("k1", OLD);
        UUID userId = UUID.randomUUID();

        AccessTokenIssuer.IssuedAccessToken token = issuer(config).issue(userId);
        Jwt decoded = JwtConfig.decoder(config, clock).decode(token.value());

        assertThat(decoded.getSubject()).isEqualTo(userId.toString());
        assertThat(decoded.getHeaders()).containsEntry("kid", "k1");
        assertThat(decoded.getExpiresAt()).isEqualTo(Instant.parse("2026-06-01T08:15:00Z"));
        assertThat(token.toString()).doesNotContain(token.value());
    }

    @Test
    void tokensSignedWithTheOldKeyStillWorkDuringRotation() {
        String oldToken = issuer(jwt("k1", OLD)).issue(UUID.randomUUID()).value();

        SecurityProperties.Jwt rotated = jwt("k2", OLD, NEW);
        String newToken = issuer(rotated).issue(UUID.randomUUID()).value();

        assertThat(JwtConfig.decoder(rotated, clock).decode(oldToken).getHeaders())
                .containsEntry("kid", "k1");
        assertThat(JwtConfig.decoder(rotated, clock).decode(newToken).getHeaders())
                .containsEntry("kid", "k2");
    }

    @Test
    void aTokenSignedWithARemovedKeyIsRefused() {
        String oldToken = issuer(jwt("k1", OLD)).issue(UUID.randomUUID()).value();

        assertThatThrownBy(() -> JwtConfig.decoder(jwt("k2", NEW), clock).decode(oldToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void anExpiredTokenIsRefusedAfterTheClockSkew() {
        SecurityProperties.Jwt config = jwt("k1", OLD);
        String token = issuer(config).issue(UUID.randomUUID()).value();

        clock.advance(Duration.ofMinutes(15).plus(JwtConfig.CLOCK_SKEW).minusSeconds(1));
        assertThat(JwtConfig.decoder(config, clock).decode(token)).isNotNull();

        clock.advance(Duration.ofSeconds(2));
        assertThatThrownBy(() -> JwtConfig.decoder(config, clock).decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void aTokenFromAnotherIssuerOrWithoutRequiredClaimsIsRefused() {
        SecurityProperties.Jwt config = jwt("k1", OLD);
        Instant now = clock.instant();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();

        String otherIssuer = JwtConfig.encoder(config)
                .encode(JwtEncoderParameters.from(
                        header,
                        JwtClaimsSet.builder()
                                .issuer("someone-else")
                                .subject(UUID.randomUUID().toString())
                                .id("1")
                                .issuedAt(now)
                                .expiresAt(now.plusSeconds(60))
                                .build()))
                .getTokenValue();
        String subjectNotAUserId = JwtConfig.encoder(config)
                .encode(JwtEncoderParameters.from(
                        header,
                        JwtClaimsSet.builder()
                                .issuer("sobola-rent")
                                .subject("admin")
                                .id("1")
                                .issuedAt(now)
                                .expiresAt(now.plusSeconds(60))
                                .build()))
                .getTokenValue();

        assertThatThrownBy(() -> JwtConfig.decoder(config, clock).decode(otherIssuer))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> JwtConfig.decoder(config, clock).decode(subjectNotAUserId))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void badSettingsStopTheAppAtStartUp() {
        assertThatThrownBy(() -> new SecurityProperties.SigningKey("k1", "too-short"))
                .hasMessageContaining("at least 32 bytes");
        assertThatThrownBy(() -> jwt("k9", OLD)).hasMessageContaining("active-key-id");
        assertThatThrownBy(() -> jwt("k1", OLD, OLD)).hasMessageContaining("Duplicate");
        assertThatThrownBy(() -> new SecurityProperties.Jwt("sobola-rent", Duration.ofHours(2), "k1", List.of(OLD)))
                .hasMessageContaining("access-token-ttl");
        assertThat(OLD.toString()).doesNotContain(OLD.secret());
    }
}
