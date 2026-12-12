package com.sobolarent.platform.security;

import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * How use cases ask "who is calling". Inject this instead of reading {@code SecurityContextHolder},
 * so use cases stay testable and never see Spring Security types.
 */
@Component
public class CurrentUser {

    public Optional<AuthenticatedUser> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof AuthenticatedUserToken token ? Optional.of(token.user()) : Optional.empty();
    }

    /** @throws ApiException.Unauthenticated if nobody is signed in */
    public AuthenticatedUser require() {
        return find().orElseThrow(() -> new ApiException.Unauthenticated(
                CommonErrorCode.UNAUTHENTICATED, "Authentication is required to access this resource."));
    }

    /**
     * The audit actor for the signed-in user. Never falls back to SYSTEM: an anonymous request is
     * not the system. Scheduled jobs pass {@link Actor#system()} themselves.
     */
    public Actor actor() {
        return Actor.user(require().id());
    }
}
