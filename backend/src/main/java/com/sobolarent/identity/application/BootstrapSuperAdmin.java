package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.domain.Credential;
import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.Role;
import com.sobolarent.identity.domain.RoleRepository;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.platform.validation.PasswordPolicy;
import com.sobolarent.platform.validation.PhoneNumbers;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates the very first SUPER_ADMIN from {@code app.identity.bootstrap-admin.*} when none exists.
 * Set the five {@code APP_IDENTITY_BOOTSTRAP_ADMIN_*} variables for ONE start, sign in, change the
 * password, then remove the variables.
 *
 * <p>Safety rules: never runs once any super admin exists; never promotes an EXISTING account (that
 * would turn "I can set an environment variable" into "I can take over any account"); the password
 * must pass the policy and must be changed at first sign-in.
 */
@Slf4j
@Component
class BootstrapSuperAdmin implements ApplicationRunner {

    static final String AUDIT_ACTION = "user.bootstrap_admin_created";

    private final IdentityProperties properties;
    private final UserRepository users;
    private final CredentialRepository credentials;
    private final RoleRepository roles;
    private final SobolaIdIssuer sobolaIds;
    private final PasswordEncoder passwordEncoder;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    BootstrapSuperAdmin(
            IdentityProperties properties,
            UserRepository users,
            CredentialRepository credentials,
            RoleRepository roles,
            SobolaIdIssuer sobolaIds,
            PasswordEncoder passwordEncoder,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.properties = properties;
        this.users = users;
        this.credentials = credentials;
        this.roles = roles;
        this.sobolaIds = sobolaIds;
        this.passwordEncoder = passwordEncoder;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        IdentityProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (admin == null) {
            return;
        }
        if (users.existsByRolesCode(Role.SUPER_ADMIN)) {
            log.info("A bootstrap admin is configured but a super admin already exists: nothing to do. "
                    + "Remove the APP_IDENTITY_BOOTSTRAP_ADMIN_* variables.");
            return;
        }
        String email = LoginIdentifier.normalizeEmail(admin.email());
        if (admin.password() == null
                || !PasswordPolicy.violations(admin.password()).isEmpty()) {
            throw new IllegalStateException("app.identity.bootstrap-admin.password does not meet the password policy: "
                    + (admin.password() == null ? "missing" : PasswordPolicy.violations(admin.password())));
        }
        if (admin.firstName() == null || admin.lastName() == null || !PhoneNumbers.isValidUganda(admin.phone())) {
            throw new IllegalStateException(
                    "app.identity.bootstrap-admin needs first-name, last-name and a valid Ugandan mobile phone");
        }
        String phone = PhoneNumbers.normalizeUganda(admin.phone());
        if (users.existsByEmail(email) || users.existsByPhone(phone)) {
            throw new IllegalStateException(
                    "Refusing to bootstrap: an account with this email or phone already exists. "
                            + "Existing accounts are never promoted this way.");
        }
        String hash = passwordEncoder.encode(admin.password());
        transaction.executeWithoutResult(status -> {
            User user = new User(
                    UuidV7.generate(clock.now()),
                    sobolaIds.next(),
                    admin.firstName().trim(),
                    admin.lastName().trim(),
                    email,
                    phone);
            user.grant(roles.findById(Role.SUPER_ADMIN).orElseThrow());
            user.markEmailVerified(clock.now());
            users.saveAndFlush(user);
            credentials.save(new Credential(user.getId(), hash, clock.now(), true));
            auditTrail.record(
                    Actor.system(),
                    AUDIT_ACTION,
                    "USER",
                    user.getId().toString(),
                    Map.of("email", email, "roles", List.of(Role.SUPER_ADMIN)));
            log.warn(
                    "Created the bootstrap SUPER_ADMIN {}. The password must be changed at first sign-in. "
                            + "Remove the APP_IDENTITY_BOOTSTRAP_ADMIN_* variables now.",
                    user.getSobolaId());
        });
    }
}
