package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Forgot password". The caller always gets the same 202, whatever happened: an unknown identifier,
 * a suspended or closed account, or a send limit all silently send nothing, so the endpoint cannot
 * be used to find out who has an account. The code goes to the channel that was typed: an email
 * address gets an email, a phone number an SMS, verified or not.
 */
@Component
public class RequestPasswordReset {

    public static final String AUDIT_ACTION = "auth.password_reset_requested";

    private final UserRepository users;
    private final VerificationCodes codes;
    private final IdentityMessages messages;
    private final AuditTrail auditTrail;

    RequestPasswordReset(
            UserRepository users, VerificationCodes codes, IdentityMessages messages, AuditTrail auditTrail) {
        this.users = users;
        this.codes = codes;
        this.messages = messages;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public void handle(String identifier) {
        LoginIdentifier parsed = LoginIdentifier.parse(identifier);
        Optional<User> account = find(users, parsed).filter(user -> user.getStatus() == UserStatus.ACTIVE);
        if (account.isEmpty()) {
            return;
        }
        User user = account.get();
        DeliveryChannel channel = parsed instanceof LoginIdentifier.Email ? DeliveryChannel.EMAIL : DeliveryChannel.SMS;
        String target = channel == DeliveryChannel.EMAIL ? user.getEmail() : user.getPhone();
        if (codes.issue(user.getId(), VerificationPurpose.PASSWORD_RESET, channel, target)
                instanceof VerificationCodes.Issue.Issued issued) {
            messages.code(user.getId(), VerificationPurpose.PASSWORD_RESET, channel, target, issued.code());
            auditTrail.record(
                    Actor.user(user.getId()),
                    AUDIT_ACTION,
                    "USER",
                    user.getId().toString(),
                    Map.of("channel", channel.name()));
        }
    }

    static Optional<User> find(UserRepository users, LoginIdentifier identifier) {
        return switch (identifier) {
            case LoginIdentifier.Email email -> users.findByEmail(email.value());
            case LoginIdentifier.Phone phone -> users.findByPhone(phone.value());
            case LoginIdentifier.Unusable unusable -> Optional.empty();
        };
    }
}
