package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentitySettings;
import com.sobolarent.identity.domain.LoginThrottle;
import com.sobolarent.identity.domain.LoginThrottleRepository;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wrong-password throttling per key: the typed sign-in identifier, or {@code reauth:<userId>} for
 * password checks of a signed-in user. Failures are recorded in their OWN transaction
 * ({@code REQUIRES_NEW}): the request that caused one is about to fail with an exception, which
 * would otherwise roll the record back, and the protection would silently never trigger.
 */
@Component
class LoginThrottling {

    static final String AUDIT_LOCKED = "auth.login_locked";
    static final Duration FAILURE_WINDOW = Duration.ofMinutes(15);
    static final Duration FORGIVE_AFTER = Duration.ofHours(24);

    private final LoginThrottleRepository throttles;
    private final Settings settings;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    LoginThrottling(LoginThrottleRepository throttles, Settings settings, AuditTrail auditTrail, BusinessClock clock) {
        this.throttles = throttles;
        this.settings = settings;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    /** Refuses with 429 and Retry-After while the key is locked. */
    @Transactional(readOnly = true)
    public void requireNotLocked(String key) {
        throttles
                .findById(TokenHasher.hash(key))
                .flatMap(throttle -> throttle.remainingLock(clock.now()))
                .ifPresent(wait -> {
                    throw new ApiException.RateLimited(
                            IdentityErrorCode.AUTH_TOO_MANY_ATTEMPTS,
                            "Too many wrong passwords. Try again later.",
                            wait);
                });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String key) {
        String hash = TokenHasher.hash(key);
        throttles.insertIfAbsent(hash, clock.now());
        LoginThrottle throttle = throttles.findForUpdate(hash).orElseThrow();
        if (throttle.recordFailure(clock.now(), policy())) {
            // The audit entry names the hashed key, never the email or phone itself.
            auditTrail.record(
                    Actor.system(),
                    AUDIT_LOCKED,
                    "LOGIN_IDENTIFIER",
                    hash.substring(0, 16),
                    Map.of(
                            "lockNumber", throttle.getLockCount(),
                            "lockedUntil", throttle.getLockedUntil().toString()));
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(String key) {
        throttles.deleteById(TokenHasher.hash(key));
    }

    private LoginThrottle.Policy policy() {
        return new LoginThrottle.Policy(
                settings.get(IdentitySettings.LOGIN_MAX_FAILED_ATTEMPTS),
                FAILURE_WINDOW,
                Duration.ofMinutes(settings.get(IdentitySettings.LOGIN_LOCK_MINUTES)),
                Duration.ofMinutes(settings.get(IdentitySettings.LOGIN_LOCK_MAX_MINUTES)),
                FORGIVE_AFTER);
    }
}
