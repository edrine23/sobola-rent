package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.Role;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.platform.validation.PhoneNumbers;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates a staff account and emails its invitation. The account starts INVITED, without a password:
 * the invitee chooses one through the link, so the admin never knows it. Only roles below the admin's
 * level (a super admin may make another super admin, within the cap of 2).
 */
@Component
public class InviteStaff {

    public static final String AUDIT_ACTION = "staff.invited";

    public record Command(String firstName, String lastName, String email, String phone, Set<String> roles) {}

    private final UserRepository users;
    private final StaffRoles staffRoles;
    private final AccountAuthority authority;
    private final StaffInvitations invitations;
    private final SobolaIdIssuer sobolaIds;
    private final IdentityProperties properties;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    InviteStaff(
            UserRepository users,
            StaffRoles staffRoles,
            AccountAuthority authority,
            StaffInvitations invitations,
            SobolaIdIssuer sobolaIds,
            IdentityProperties properties,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.users = users;
        this.staffRoles = staffRoles;
        this.authority = authority;
        this.invitations = invitations;
        this.sobolaIds = sobolaIds;
        this.properties = properties;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    @Transactional
    public AdminAccountView handle(Command command) {
        UUID actorId = currentUser.require().id();
        String email = LoginIdentifier.normalizeEmail(command.email());
        if (!properties.isStaffEmail(email)) {
            throw new ApiException.BusinessRuleViolation(
                    IdentityErrorCode.STAFF_EMAIL_REQUIRED, "Staff accounts use an organisation email address.");
        }
        String phone = command.phone() == null || command.phone().isBlank()
                ? null
                : PhoneNumbers.normalizeUganda(command.phone());
        Set<Role> roles = staffRoles.resolve(command.roles());
        staffRoles.requireGrantable(authority.levelOf(actorId), roles);
        if (roles.stream().anyMatch(role -> Role.SUPER_ADMIN.equals(role.getCode()))) {
            staffRoles.requireRoomForAnotherSuperAdmin();
        }
        if (users.existsByEmail(email)) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.EMAIL_ALREADY_REGISTERED, "An account with this email address already exists.");
        }
        if (phone != null && users.existsByPhone(phone)) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.PHONE_ALREADY_REGISTERED,
                    "An account with this phone number already exists. Staff accounts need their own number, or none.");
        }

        User user = User.invitedStaff(
                UuidV7.generate(clock.now()),
                sobolaIds.next(),
                command.firstName().trim(),
                command.lastName().trim(),
                email,
                phone);
        roles.forEach(user::grant);
        users.saveAndFlush(user);
        invitations.send(user, actorId);
        auditTrail.record(
                currentUser.actor(),
                AUDIT_ACTION,
                "USER",
                user.getId().toString(),
                Map.of("email", email, "roles", new TreeSet<>(user.roleCodes())));
        return AdminAccountView.of(user, true);
    }
}
