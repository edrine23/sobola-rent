package com.sobolarent.platform.security;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * What a request with a valid access token is authenticated as. Its authorities are exactly the
 * user's permissions (no {@code ROLE_} entries), so {@code hasAuthority('resource:action')} is the
 * only kind of check that can pass. The raw token is not kept.
 */
class AuthenticatedUserToken extends AbstractAuthenticationToken {

    private final AuthenticatedUser user;

    AuthenticatedUserToken(AuthenticatedUser user) {
        super(user.permissions().stream().map(SimpleGrantedAuthority::new).toList());
        this.user = user;
        setAuthenticated(true);
    }

    AuthenticatedUser user() {
        return user;
    }

    @Override
    public Object getPrincipal() {
        return user;
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public String getName() {
        return user.id().toString();
    }
}
