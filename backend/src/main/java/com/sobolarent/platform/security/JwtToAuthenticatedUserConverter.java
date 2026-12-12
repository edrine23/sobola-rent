package com.sobolarent.platform.security;

import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Runs after Spring Security has checked the token's signature, expiry and issuer. Turns the token's
 * user id into the current {@link AuthenticatedUser}, and refuses tokens whose account is gone or
 * inactive, or that were issued before the account's cut-off. Every refusal is the same 401: the
 * client's only correct reaction is to refresh, or sign in again.
 */
@Component
class JwtToAuthenticatedUserConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final AuthenticatedUserCache cache;

    JwtToAuthenticatedUserConverter(AuthenticatedUserCache cache) {
        this.cache = cache;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject()); // shape already checked by the decoder
        AuthenticatedUser user =
                cache.get(userId).orElseThrow(() -> new InvalidBearerTokenException("Unknown account"));
        if (!user.active()) {
            throw new InvalidBearerTokenException("Account is not active");
        }
        if (!user.acceptsTokenIssuedAt(jwt.getIssuedAt())) {
            throw new InvalidBearerTokenException("Token was revoked");
        }
        return new AuthenticatedUserToken(user);
    }
}
