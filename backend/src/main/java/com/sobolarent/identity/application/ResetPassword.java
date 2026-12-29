package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.identity.domain.VerificationCode;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sets a new password with a reset code. Order matters:
 *
 * <ol>
 *   <li>the code is checked FIRST: before that, every answer is the same "code invalid", so nobody
 *       can learn whether an account exists or test candidate passwords against it;
 *   <li>then the new password's account rules and its bcrypt hash, outside any transaction;
 *   <li>finally, in one transaction: the code is used up, the password changes, every session ends
 *       (live access tokens included), the channel counts as verified, and the OTHER channel is told
 *       (if a recycled SIM was used to take the account, the real owner hears of it).
 * </ol>
 *
 * Afterwards the sign-in lockout of the account's email and phone is lifted: whoever was locked out
 * has just proven they own the account.
 */
@Component
public class ResetPassword {

    public static final String AUDIT_ACTION = "auth.password_reset";

    public record Command(String identifier, String code, String newPassword) {
        @Override
        public String toString() {
            return "ResetPassword.Command[identifier=" + identifier + ", code=***, newPassword=***]";
        }
    }

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final VerificationCodes codes;
    private final PasswordChecks passwordChecks;
    private final SessionIssuer sessions;
    private final LoginThrottling throttling;
    private final IdentityMessages messages;
    private final AuthenticatedUserCache userCache;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    ResetPassword(
            UserRepository users,
            CredentialRepository credentials,
            VerificationCodes codes,
            PasswordChecks passwordChecks,
            SessionIssuer sessions,
            LoginThrottling throttling,
            IdentityMessages messages,
            AuthenticatedUserCache userCache,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.users = users;
        this.credentials = credentials;
        this.codes = codes;
        this.passwordChecks = passwordChecks;
        this.sessions = sessions;
        this.throttling = throttling;
        this.messages = messages;
        this.userCache = userCache;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    public void handle(Command command) {
        User user = RequestPasswordReset.find(users, LoginIdentifier.parse(command.identifier()))
                .filter(candidate -> candidate.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(VerificationCodes::invalid);
        Credential credential = credentials.findById(user.getId()).orElseThrow(VerificationCodes::invalid);

        codes.check(user.getId(), VerificationPurpose.PASSWORD_RESET, command.code());
        String newHash = passwordChecks.hashNewPassword(user, command.newPassword(), credential.getPasswordHash());

        transaction.executeWithoutResult(status -> {
            Instant now = clock.now();
            VerificationCode used = codes.consume(user.getId(), VerificationPurpose.PASSWORD_RESET, command.code());
            Credential fresh = credentials.findById(user.getId()).orElseThrow();
            fresh.changePassword(newHash, now);
            fresh.cutOffTokens(now);
            sessions.endAll(user.getId(), RefreshToken.RevokedReason.PASSWORD_CHANGED);

            User current = users.findById(user.getId()).orElseThrow();
            current.markVerified(used.getChannel(), used.getTarget(), now);
            if (used.getChannel() == DeliveryChannel.EMAIL) {
                if (current.hasPhone()) {
                    messages.passwordChanged(current.getId(), DeliveryChannel.SMS, current.getPhone());
                }
            } else {
                messages.passwordChanged(current.getId(), DeliveryChannel.EMAIL, current.getEmail());
            }
            auditTrail.record(
                    Actor.user(user.getId()),
                    AUDIT_ACTION,
                    "USER",
                    user.getId().toString(),
                    Map.of("channel", used.getChannel().name()));
            userCache.evictAfterCommit(user.getId());
        });
        throttling.recordSuccess("login:" + user.getEmail());
        if (user.hasPhone()) {
            throttling.recordSuccess("login:" + user.getPhone());
        }
    }
}
