package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** "Send me a code" for my own email or phone. Sign-up already sent the first ones. */
@Component
public class SendVerificationCode {

    public static final String AUDIT_ACTION = "user.verification_code_sent";

    public enum Outcome {
        SENT,
        ALREADY_VERIFIED
    }

    private final UserRepository users;
    private final VerificationCodes codes;
    private final IdentityMessages messages;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    SendVerificationCode(
            UserRepository users,
            VerificationCodes codes,
            IdentityMessages messages,
            CurrentUser currentUser,
            AuditTrail auditTrail) {
        this.users = users;
        this.codes = codes;
        this.messages = messages;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public Outcome handle(DeliveryChannel channel) {
        UUID me = currentUser.require().id();
        User user = users.findById(me).orElseThrow();
        if (channel == DeliveryChannel.EMAIL ? user.isEmailVerified() : user.isPhoneVerified()) {
            return Outcome.ALREADY_VERIFIED;
        }
        if (channel == DeliveryChannel.SMS && !user.hasPhone()) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.NO_PHONE_ON_ACCOUNT, "Add a phone number to your account first.");
        }
        VerificationPurpose purpose = VerificationPurpose.verification(channel);
        String target = channel == DeliveryChannel.EMAIL ? user.getEmail() : user.getPhone();
        String code = codes.issueOrRefuse(me, purpose, channel, target);
        messages.code(me, purpose, channel, target, code);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", me.toString(), Map.of("purpose", purpose.name()));
        return Outcome.SENT;
    }
}
