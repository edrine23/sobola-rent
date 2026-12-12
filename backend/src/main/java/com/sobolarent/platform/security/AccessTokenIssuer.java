package com.sobolarent.platform.security;

import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * Issues short-lived access tokens (15 minutes by default). Used by the identity module at sign-in
 * and refresh.
 *
 * <p>A token carries only WHO (the user id) and WHEN (issued, expires), plus a unique id. Roles,
 * permissions and account status are looked up on each request from the cached {@link
 * AuthenticatedUser}, so a suspension or role change applies within the cache time (60 seconds)
 * instead of living on inside tokens already handed out.
 */
@Component
public class AccessTokenIssuer {

    private final JwtEncoder encoder;
    private final SecurityProperties.Jwt properties;
    private final BusinessClock clock;

    AccessTokenIssuer(JwtEncoder encoder, SecurityProperties properties, BusinessClock clock) {
        this.encoder = encoder;
        this.properties = properties.jwt();
        this.clock = clock;
    }

    public IssuedAccessToken issue(UUID userId) {
        // JWT times have one-second precision: truncate so what we return matches what we sign.
        Instant issuedAt = clock.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plus(properties.accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(userId.toString())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256)
                .keyId(properties.activeKeyId())
                .type("JWT")
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedAccessToken(token, expiresAt);
    }

    public record IssuedAccessToken(String value, Instant expiresAt) {
        @Override
        public String toString() {
            return "IssuedAccessToken[value=***, expiresAt=" + expiresAt + "]"; // never log the token
        }
    }
}
