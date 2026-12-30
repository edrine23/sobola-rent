package com.sobolarent.identity;

import java.util.UUID;

/**
 * An account as other modules see it ({@link IdentityApi#findAccount}).
 *
 * @param email always present, lower case
 * @param phone the canonical {@code +256} number; null when the account has none (staff, or a
 *     number released because the network gave it to someone else)
 * @param active false when the account is invited, suspended or deactivated
 * @param identityVerified staff approved the person's national ID (verification module)
 * @param staff the account holds at least one staff role
 */
public record MemberAccount(
        UUID id,
        String sobolaId,
        String firstName,
        String lastName,
        String email,
        String phone,
        boolean active,
        boolean emailVerified,
        boolean phoneVerified,
        boolean identityVerified,
        boolean staff) {}
