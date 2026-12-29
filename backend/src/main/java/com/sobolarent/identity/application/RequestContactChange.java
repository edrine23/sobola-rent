package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.validation.PhoneNumbers;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Step 1 of changing my email or phone: prove it is me (password), then a code goes to the NEW
 * address. Nothing changes yet; the current address keeps working, so a typo cannot lock anyone
 * out. The new value travels in the code row and is applied only when the code confirms it.
 */
@Component
public class RequestContactChange {

    public static final String AUDIT_ACTION = "user.contact_change_requested";

    public record Command(DeliveryChannel channel, String password, String newValue) {
        @Override
        public String toString() {
            return "RequestContactChange.Command[" + channel + ", newValue=" + newValue + ", password=***]";
        }
    }

    private final UserRepository users;
    private final CredentialRepository credentials;
    private final PasswordChecks passwordChecks;
    private final VerificationCodes codes;
    private final IdentityMessages messages;
    private final IdentityProperties properties;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final TransactionTemplate transaction;

    RequestContactChange(
            UserRepository users,
            CredentialRepository credentials,
            PasswordChecks passwordChecks,
            VerificationCodes codes,
            IdentityMessages messages,
            IdentityProperties properties,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            TransactionTemplate transaction) {
        this.users = users;
        this.credentials = credentials;
        this.passwordChecks = passwordChecks;
        this.codes = codes;
        this.messages = messages;
        this.properties = properties;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.transaction = transaction;
    }

    public void handle(Command command) {
        UUID me = currentUser.require().id();
        DeliveryChannel channel = command.channel();
        String target = channel == DeliveryChannel.EMAIL
                ? LoginIdentifier.normalizeEmail(command.newValue())
                : PhoneNumbers.normalizeUganda(command.newValue());

        // bcrypt work, before the transaction opens
        passwordChecks.requireCurrentPassword(
                me, command.password(), credentials.findById(me).orElseThrow().getPasswordHash());
        requireAcceptable(channel, target, users.findWithRolesById(me).orElseThrow());

        VerificationPurpose purpose = VerificationPurpose.change(channel);
        transaction.executeWithoutResult(status -> {
            String code = codes.issueOrRefuse(me, purpose, channel, target);
            messages.code(me, purpose, channel, target, code);
            auditTrail.record(
                    currentUser.actor(), AUDIT_ACTION, "USER", me.toString(), Map.of("channel", channel.name()));
        });
    }

    /** Run again at confirmation: someone may have taken the address in between. Needs roles loaded. */
    void requireAcceptable(DeliveryChannel channel, String target, User user) {
        if (channel == DeliveryChannel.EMAIL) {
            if (target.equals(user.getEmail())) {
                throw unchanged();
            }
            // Staff stay on organisation addresses, members stay off them.
            if (user.isStaff() && !properties.isStaffEmail(target)) {
                throw new ApiException.BusinessRuleViolation(
                        IdentityErrorCode.STAFF_EMAIL_REQUIRED, "Staff accounts use an organisation email address.");
            }
            if (!user.isStaff() && properties.isStaffEmail(target)) {
                throw new ApiException.BusinessRuleViolation(
                        IdentityErrorCode.STAFF_EMAIL_NOT_ALLOWED,
                        "Organisation addresses are reserved for staff accounts.");
            }
            if (users.existsByEmail(target)) {
                throw new ApiException.Conflict(
                        IdentityErrorCode.EMAIL_ALREADY_REGISTERED,
                        "An account with this email address already exists.");
            }
        } else {
            if (target.equals(user.getPhone())) {
                throw unchanged();
            }
            if (users.existsByPhone(target)) {
                throw new ApiException.Conflict(
                        IdentityErrorCode.PHONE_ALREADY_REGISTERED,
                        "An account with this phone number already exists.");
            }
        }
    }

    private static ApiException unchanged() {
        return new ApiException.BusinessRuleViolation(
                IdentityErrorCode.CONTACT_UNCHANGED, "That is already your current one.");
    }
}
