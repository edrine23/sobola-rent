package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Change my password while signed in. The current password is required. Every session ends, live
 * access tokens included, and THIS device gets a fresh session in the response, so the user stays
 * signed in here and only here. It also satisfies a forced password change.
 */
@Component
public class ChangePassword {

    public static final String AUDIT_ACTION = "auth.password_changed";

    public record Command(String currentPassword, String newPassword) {
        @Override
        public String toString() {
            return "ChangePassword.Command[***]";
        }
    }

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final PasswordChecks passwordChecks;
    private final SessionIssuer sessions;
    private final AuthenticatedUserCache userCache;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    ChangePassword(
            UserRepository users,
            CredentialRepository credentials,
            PasswordChecks passwordChecks,
            SessionIssuer sessions,
            AuthenticatedUserCache userCache,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.users = users;
        this.credentials = credentials;
        this.passwordChecks = passwordChecks;
        this.sessions = sessions;
        this.userCache = userCache;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    public Session handle(Command command) {
        UUID me = currentUser.require().id();
        User user = users.findById(me).orElseThrow();
        Credential credential = credentials.findById(me).orElseThrow();
        // bcrypt work, before the transaction opens
        passwordChecks.requireCurrentPassword(me, command.currentPassword(), credential.getPasswordHash());
        String newHash = passwordChecks.hashNewPassword(user, command.newPassword(), credential.getPasswordHash());
        return transaction.execute(status -> {
            Instant now = clock.now();
            Credential fresh = credentials.findById(me).orElseThrow();
            fresh.changePassword(newHash, now);
            fresh.cutOffTokens(now);
            sessions.endAll(me, RefreshToken.RevokedReason.PASSWORD_CHANGED);
            auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", me.toString(), Map.of());
            userCache.evictAfterCommit(me);
            return sessions.start(users.findWithRolesById(me).orElseThrow());
        });
    }
}
