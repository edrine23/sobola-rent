package com.sobolarent.identity.application;

import com.sobolarent.identity.SignUpTerms;
import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.Role;
import com.sobolarent.identity.domain.RoleRepository;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.platform.validation.PhoneNumbers;
import java.util.Map;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign-up. Creates an active MEMBER with a new Sobola ID and signs them straight in, so an app needs
 * one round trip, not two. Signing up never makes anyone a tenant or a landlord. The first codes to
 * verify the email and the phone are sent with it, and the Terms of Service and Privacy Notice
 * versions the person was shown are recorded as accepted ({@link SignUpTerms}).
 *
 * <p>The password is hashed BEFORE the transaction opens: bcrypt is slow on purpose and must not
 * hold a database connection while it works.
 */
@Component
public class RegisterMember {

    public static final String AUDIT_ACTION = "user.registered";

    /**
     * The request, already validated (names, email format, Ugandan phone, password policy).
     *
     * @param termsVersion the Terms of Service version the person was shown
     * @param privacyVersion the Privacy Notice version the person was shown
     */
    public record Command(
            String firstName,
            String lastName,
            String email,
            String phone,
            String password,
            int termsVersion,
            int privacyVersion) {
        @Override
        public String toString() {
            return "RegisterMember.Command[email=" + email + ", password=***]";
        }
    }

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final RoleRepository roles;
    private final SobolaIdIssuer sobolaIds;
    private final PasswordEncoder passwordEncoder;
    private final SessionIssuer sessions;
    private final AuditTrail auditTrail;
    private final VerificationCodes codes;
    private final IdentityMessages messages;
    private final SignUpTerms signUpTerms;
    private final IdentityProperties properties;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    RegisterMember(
            UserRepository users,
            CredentialRepository credentials,
            RoleRepository roles,
            SobolaIdIssuer sobolaIds,
            PasswordEncoder passwordEncoder,
            SessionIssuer sessions,
            AuditTrail auditTrail,
            VerificationCodes codes,
            IdentityMessages messages,
            SignUpTerms signUpTerms,
            IdentityProperties properties,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.users = users;
        this.credentials = credentials;
        this.roles = roles;
        this.sobolaIds = sobolaIds;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.auditTrail = auditTrail;
        this.codes = codes;
        this.messages = messages;
        this.signUpTerms = signUpTerms;
        this.properties = properties;
        this.clock = clock;
        this.transaction = transaction;
    }

    public Session handle(Command command) {
        String firstName = command.firstName().trim();
        String lastName = command.lastName().trim();
        String email = LoginIdentifier.normalizeEmail(command.email());
        String phone = PhoneNumbers.normalizeUganda(command.phone());
        if (properties.isStaffEmail(email)) {
            throw new ApiException.BusinessRuleViolation(
                    IdentityErrorCode.STAFF_EMAIL_NOT_ALLOWED,
                    "Staff accounts are created by an administrator; use a personal email address.");
        }
        PasswordChecks.requireNotPersonal(
                command.password(), PasswordChecks.personalDetails(firstName, lastName, email, phone));
        // Friendly early answers. The unique indexes remain the real guarantee.
        if (users.existsByEmail(email)) {
            throw emailTaken();
        }
        if (users.existsByPhone(phone)) {
            throw phoneTaken();
        }
        String passwordHash = passwordEncoder.encode(command.password());
        // A Sobola ID clash with a concurrent sign-up is astronomically rare: one retry settles it.
        for (int attempt = 1; ; attempt++) {
            try {
                return transaction.execute(status -> create(
                        firstName,
                        lastName,
                        email,
                        phone,
                        passwordHash,
                        command.termsVersion(),
                        command.privacyVersion()));
            } catch (DataIntegrityViolationException ex) {
                // Two sign-ups with the same email or phone at the same moment: both passed the early
                // check, the unique index stopped the second. Give it the same answer.
                String constraint = constraintName(ex);
                if ("uq_user_account_email".equals(constraint)) {
                    throw emailTaken();
                }
                if ("uq_user_account_phone".equals(constraint)) {
                    throw phoneTaken();
                }
                if (!"uq_user_account_sobola_id".equals(constraint) || attempt == 2) {
                    throw ex;
                }
            }
        }
    }

    private Session create(
            String firstName,
            String lastName,
            String email,
            String phone,
            String passwordHash,
            int termsVersion,
            int privacyVersion) {
        User user = new User(UuidV7.generate(clock.now()), sobolaIds.next(), firstName, lastName, email, phone);
        user.grant(roles.findById(Role.MEMBER).orElseThrow());
        users.saveAndFlush(user);
        credentials.save(new Credential(user.getId(), passwordHash, clock.now(), false));
        // A stale version or no published terms throws here and rolls the whole sign-up back.
        signUpTerms.recordAcceptance(user.getId(), termsVersion, privacyVersion);
        auditTrail.record(
                Actor.user(user.getId()),
                AUDIT_ACTION,
                "USER",
                user.getId().toString(),
                Map.of("sobolaId", user.getSobolaId()));
        sendFirstCode(user, VerificationPurpose.EMAIL_VERIFICATION, DeliveryChannel.EMAIL, email);
        sendFirstCode(user, VerificationPurpose.PHONE_VERIFICATION, DeliveryChannel.SMS, phone);
        return sessions.start(user);
    }

    /** A brand-new account passes every send limit, except the daily SMS cap of a number in heavy use. */
    private void sendFirstCode(User user, VerificationPurpose purpose, DeliveryChannel channel, String target) {
        if (codes.issue(user.getId(), purpose, channel, target) instanceof VerificationCodes.Issue.Issued issued) {
            messages.code(user.getId(), purpose, channel, target, issued.code());
        }
    }

    private static ApiException emailTaken() {
        return new ApiException.Conflict(
                IdentityErrorCode.EMAIL_ALREADY_REGISTERED, "An account with this email address already exists.");
    }

    private static ApiException phoneTaken() {
        return new ApiException.Conflict(
                IdentityErrorCode.PHONE_ALREADY_REGISTERED, "An account with this phone number already exists.");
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
