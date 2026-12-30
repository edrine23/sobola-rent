package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * An account as staff see it. Never credentials, tokens or codes.
 *
 * @param invitationPending an INVITED account whose invitation can still be accepted
 */
public record AdminAccountView(
        UUID id,
        String sobolaId,
        String firstName,
        String lastName,
        String email,
        String phone,
        String status,
        boolean emailVerified,
        boolean phoneVerified,
        boolean identityVerified,
        boolean staff,
        Set<String> roles,
        boolean invitationPending,
        Instant createdAt) {

    /** Call with roles loaded. */
    static AdminAccountView of(User user, boolean invitationPending) {
        return new AdminAccountView(
                user.getId(),
                user.getSobolaId(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getPhone(),
                user.getStatus().name(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.isIdentityVerified(),
                user.isStaff(),
                user.roleCodes(),
                invitationPending,
                user.getCreatedAt());
    }
}
