package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.VerificationCode;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Proves my email or phone with the code sent to it. Idempotent: an already verified channel is
 * simply fine. The cached snapshot is evicted, so actions that need a verified channel open at once.
 */
@Component
public class ConfirmVerificationCode {

    public static final String AUDIT_EMAIL_VERIFIED = "user.email_verified";
    public static final String AUDIT_PHONE_VERIFIED = "user.phone_verified";

    private final UserRepository users;
    private final VerificationCodes codes;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final AuthenticatedUserCache userCache;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    ConfirmVerificationCode(
            UserRepository users,
            VerificationCodes codes,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            AuthenticatedUserCache userCache,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.users = users;
        this.codes = codes;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.userCache = userCache;
        this.clock = clock;
        this.transaction = transaction;
    }

    public void handle(DeliveryChannel channel, String code) {
        UUID me = currentUser.require().id();
        User current = users.findById(me).orElseThrow();
        if (channel == DeliveryChannel.EMAIL ? current.isEmailVerified() : current.isPhoneVerified()) {
            return;
        }
        VerificationPurpose purpose = VerificationPurpose.verification(channel);
        codes.check(me, purpose, code); // its own transaction: a wrong guess is counted

        transaction.executeWithoutResult(status -> {
            VerificationCode used = codes.consume(me, purpose, code);
            User user = users.findById(me).orElseThrow();
            // The code proves the address it was SENT to. If the account's address changed since,
            // it verifies nothing.
            if (user.markVerified(used.getChannel(), used.getTarget(), clock.now())) {
                auditTrail.record(
                        currentUser.actor(),
                        channel == DeliveryChannel.EMAIL ? AUDIT_EMAIL_VERIFIED : AUDIT_PHONE_VERIFIED,
                        "USER",
                        me.toString(),
                        Map.of());
                userCache.evictAfterCommit(me);
            }
        });
    }
}
