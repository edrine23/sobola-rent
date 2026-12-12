package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.AuthenticatedUserLoader;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plugs identity into the platform's security: builds the snapshot the security filter caches for
 * 60 seconds. From this bean on, tokens of real accounts authenticate.
 */
@Component
class IdentityAuthenticatedUserLoader implements AuthenticatedUserLoader {

    private final UserRepository users;
    private final CredentialRepository credentials;

    IdentityAuthenticatedUserLoader(UserRepository users, CredentialRepository credentials) {
        this.users = users;
        this.credentials = credentials;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AuthenticatedUser> load(UUID userId) {
        return users.findWithRolesById(userId).map(user -> {
            Optional<Credential> credential = credentials.findById(userId);
            return new AuthenticatedUser(
                    user.getId(),
                    user.getStatus().canSignIn() && credential.isPresent(),
                    user.roleCodes(),
                    user.permissions(),
                    user.staffLevel(),
                    credential.map(Credential::isMustChangePassword).orElse(false),
                    credential.map(Credential::getTokensValidAfter).orElse(null));
        });
    }
}
