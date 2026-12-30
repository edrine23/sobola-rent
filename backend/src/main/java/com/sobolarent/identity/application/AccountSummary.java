package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import java.util.Set;
import java.util.UUID;

/** The account as the apps see it after sign-in, refresh or sign-up. */
public record AccountSummary(
        UUID id,
        String sobolaId,
        String firstName,
        String lastName,
        String email,
        String phone,
        boolean emailVerified,
        boolean phoneVerified,
        boolean identityVerified,
        Set<String> roles) {

    /** Call with roles loaded ({@code findWithRolesById}). */
    static AccountSummary of(User user) {
        return new AccountSummary(
                user.getId(),
                user.getSobolaId(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getPhone(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.isIdentityVerified(),
                user.roleCodes());
    }
}
