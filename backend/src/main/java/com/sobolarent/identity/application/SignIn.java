package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.support.TokenGenerator;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign in with email or phone. A wrong password and an unknown account give the SAME answer and take
 * the same time: for an unknown account a dummy hash is still checked, so response timing cannot
 * reveal which accounts exist.
 */
@Component
public class SignIn {

    public static final String AUDIT_ACTION = "auth.login_succeeded";

    public record Command(String identifier, String password) {
        @Override
        public String toString() {
            return "SignIn.Command[identifier=" + identifier + ", password=***]";
        }
    }

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final PasswordEncoder passwordEncoder;
    private final SessionIssuer sessions;
    private final AuditTrail auditTrail;
    private final LoginThrottling throttling;
    private final TransactionTemplate transaction;

    /** A real bcrypt hash of a random value: checking against it costs the same as a real check. */
    private final String dummyHash;

    SignIn(
            UserRepository users,
            CredentialRepository credentials,
            PasswordEncoder passwordEncoder,
            SessionIssuer sessions,
            AuditTrail auditTrail,
            LoginThrottling throttling,
            TransactionTemplate transaction) {
        this.users = users;
        this.credentials = credentials;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.auditTrail = auditTrail;
        this.throttling = throttling;
        this.transaction = transaction;
        this.dummyHash = passwordEncoder.encode(TokenGenerator.newToken());
    }

    public Session handle(Command command) {
        LoginIdentifier identifier = LoginIdentifier.parse(command.identifier());
        // Throttled per typed identifier, whether or not an account exists for it: a lockout
        // reveals nothing about which accounts exist. Checked even before a correct password.
        String throttleKey = throttleKey(identifier, command.identifier());
        throttling.requireNotLocked(throttleKey);
        Optional<User> candidate = switch (identifier) {
            case LoginIdentifier.Email email -> users.findByEmail(email.value());
            case LoginIdentifier.Phone phone -> users.findByPhone(phone.value());
            case LoginIdentifier.Unusable unusable -> Optional.empty();
        };
        Optional<Credential> credential = candidate.flatMap(user -> credentials.findById(user.getId()));
        // Slow on purpose (bcrypt), and outside any transaction.
        String hash = credential.map(Credential::getPasswordHash).orElse(dummyHash);
        boolean matches = passwordEncoder.matches(command.password(), hash);
        if (credential.isEmpty() || !matches) {
            throttling.recordFailure(throttleKey);
            throw invalidCredentials();
        }
        throttling.recordSuccess(throttleKey);
        String upgradedHash = passwordEncoder.upgradeEncoding(hash) ? passwordEncoder.encode(command.password()) : null;
        return transaction.execute(status -> {
            User user = users.findWithRolesById(credential.get().getUserId()).orElseThrow(SignIn::invalidCredentials);
            // Only now, after the password proved who is asking, may we say WHY sign-in is refused.
            switch (user.getStatus()) {
                case SUSPENDED ->
                    throw new ApiException.Forbidden(
                            IdentityErrorCode.ACCOUNT_SUSPENDED, "This account is suspended. Contact support.");
                case DEACTIVATED ->
                    throw new ApiException.Forbidden(
                            IdentityErrorCode.ACCOUNT_DEACTIVATED, "This account has been closed.");
                case INVITED -> throw invalidCredentials();
                case ACTIVE -> {}
            }
            if (upgradedHash != null) {
                credentials.findById(user.getId()).ifPresent(c -> c.upgradeHash(upgradedHash));
            }
            auditTrail.record(
                    Actor.user(user.getId()), AUDIT_ACTION, "USER", user.getId().toString(), Map.of());
            return sessions.start(user);
        });
    }

    /** One key per person however they type it: the canonical email or +256 phone. */
    static String throttleKey(LoginIdentifier identifier, String typed) {
        return switch (identifier) {
            case LoginIdentifier.Email email -> "login:" + email.value();
            case LoginIdentifier.Phone phone -> "login:" + phone.value();
            case LoginIdentifier.Unusable unusable ->
                "login:" + (typed == null ? "" : typed.strip().toLowerCase(java.util.Locale.ROOT));
        };
    }

    static ApiException invalidCredentials() {
        return new ApiException.Unauthenticated(
                IdentityErrorCode.AUTH_INVALID_CREDENTIALS, "The email/phone or password is incorrect.");
    }
}
