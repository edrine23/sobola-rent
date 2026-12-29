package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.VerificationCodeRepository;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.support.Masking;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes a phone number the network has given to someone else. The number leaves the account with
 * its verification; every live code sent to it ends (a pending SMS reset code would otherwise reach
 * the new holder); every session ends; the owner is emailed. They sign in by email and add their new
 * number themselves.
 */
@Component
public class ReleasePhone {

    public static final String AUDIT_ACTION = "user.phone_released";

    private final AccountAuthority authority;
    private final VerificationCodeRepository codes;
    private final AccountSessions sessions;
    private final IdentityMessages messages;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    ReleasePhone(
            AccountAuthority authority,
            VerificationCodeRepository codes,
            AccountSessions sessions,
            IdentityMessages messages,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.authority = authority;
        this.codes = codes;
        this.sessions = sessions;
        this.messages = messages;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    @Transactional
    public void handle(UUID userId, String reason) {
        User target = authority.requireManageable(currentUser.require().id(), userId);
        if (!target.hasPhone()) {
            throw new ApiException.Conflict(IdentityErrorCode.NO_PHONE_ON_ACCOUNT, "This account has no phone number.");
        }
        String email = target.getEmail();
        String released = target.releasePhone();
        // A bulk update: flushes the change above first, then ends the codes.
        codes.revokeLiveSentTo(userId, DeliveryChannel.SMS, released, clock.now());
        sessions.endAll(userId);
        messages.phoneReleased(userId, email, released);
        auditTrail.record(
                currentUser.actor(),
                AUDIT_ACTION,
                "USER",
                userId.toString(),
                Map.of("phone", Masking.phone(released), "reason", reason));
    }
}
