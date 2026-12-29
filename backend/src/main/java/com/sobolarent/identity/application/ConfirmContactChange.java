package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.VerificationCode;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.support.Masking;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Step 2 of changing my email or phone: the code from the new address applies the change. The new
 * value is verified on the spot (receiving the code proved it), the OLD address is told, every
 * session ends (live access tokens included), and this device gets a fresh session in the answer.
 */
@Component
public class ConfirmContactChange {

    public static final String AUDIT_EMAIL_CHANGED = "user.email_changed";
    public static final String AUDIT_PHONE_CHANGED = "user.phone_changed";

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final VerificationCodes codes;
    private final RequestContactChange rules;
    private final SessionIssuer sessions;
    private final IdentityMessages messages;
    private final AuthenticatedUserCache userCache;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    ConfirmContactChange(
            UserRepository users,
            CredentialRepository credentials,
            VerificationCodes codes,
            RequestContactChange rules,
            SessionIssuer sessions,
            IdentityMessages messages,
            AuthenticatedUserCache userCache,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.users = users;
        this.credentials = credentials;
        this.codes = codes;
        this.rules = rules;
        this.sessions = sessions;
        this.messages = messages;
        this.userCache = userCache;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    public Session handle(DeliveryChannel channel, String code) {
        UUID me = currentUser.require().id();
        VerificationPurpose purpose = VerificationPurpose.change(channel);
        codes.check(me, purpose, code); // its own transaction: a wrong guess is counted

        try {
            return transaction.execute(status -> {
                Instant now = clock.now();
                VerificationCode used = codes.consume(me, purpose, code);
                User user = users.findWithRolesById(me).orElseThrow();
                rules.requireAcceptable(channel, used.getTarget(), user);

                String old = channel == DeliveryChannel.EMAIL ? user.getEmail() : user.getPhone();
                if (channel == DeliveryChannel.EMAIL) {
                    user.changeEmail(used.getTarget(), now);
                } else {
                    user.changePhone(used.getTarget(), now);
                }
                users.saveAndFlush(user); // a unique-index clash surfaces here, inside the try
                if (old != null) { // adding a phone to an account without one: nobody to warn
                    messages.contactChanged(me, channel, old, used.getTarget());
                }
                credentials.findById(me).orElseThrow().cutOffTokens(now);
                sessions.endAll(me, RefreshToken.RevokedReason.CONTACT_CHANGED);
                auditTrail.record(
                        currentUser.actor(),
                        channel == DeliveryChannel.EMAIL ? AUDIT_EMAIL_CHANGED : AUDIT_PHONE_CHANGED,
                        "USER",
                        me.toString(),
                        Map.of("from", mask(channel, old), "to", mask(channel, used.getTarget())));
                userCache.evictAfterCommit(me);
                return sessions.start(user);
            });
        } catch (DataIntegrityViolationException ex) {
            // Someone registered the same address between our check and the commit.
            String constraint = constraintName(ex);
            if ("uq_user_account_email".equals(constraint)) {
                throw new ApiException.Conflict(
                        IdentityErrorCode.EMAIL_ALREADY_REGISTERED,
                        "That email address now belongs to another account.");
            }
            if ("uq_user_account_phone".equals(constraint)) {
                throw new ApiException.Conflict(
                        IdentityErrorCode.PHONE_ALREADY_REGISTERED,
                        "That phone number now belongs to another account.");
            }
            throw ex;
        }
    }

    private static String mask(DeliveryChannel channel, String value) {
        if (value == null) {
            return "none";
        }
        return channel == DeliveryChannel.EMAIL ? Masking.email(value) : Masking.phone(value);
    }

    private static String constraintName(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return violation.getConstraintName();
            }
        }
        return null;
    }
}
