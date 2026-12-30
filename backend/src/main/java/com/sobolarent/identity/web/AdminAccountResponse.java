package com.sobolarent.identity.web;

import com.sobolarent.identity.application.AdminAccountView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An account as staff see it. Never credentials, tokens or codes. */
record AdminAccountResponse(
        UUID id,
        @Schema(example = "SBL-7K3M-9QX2") String sobolaId,
        @Schema(example = "Grace") String firstName,
        @Schema(example = "Nansubuga") String lastName,
        @Schema(example = "grace.nansubuga@sobolarent.com") String email,

        @Schema(example = "+256701234567", description = "Null when the account has none")
        String phone,

        @Schema(
                example = "ACTIVE",
                allowableValues = {"INVITED", "ACTIVE", "SUSPENDED", "DEACTIVATED"})
        String status,

        boolean emailVerified,
        boolean phoneVerified,

        @Schema(description = "Staff verified the national ID (verification module)")
        boolean identityVerified,

        @Schema(description = "Holds at least one staff role")
        boolean staff,

        @Schema(example = "[\"SUPPORT_ADMIN\"]") List<String> roles,

        @Schema(description = "INVITED, and the invitation link can still be used")
        boolean invitationPending,

        Instant createdAt) {

    static AdminAccountResponse of(AdminAccountView view) {
        return new AdminAccountResponse(
                view.id(),
                view.sobolaId(),
                view.firstName(),
                view.lastName(),
                view.email(),
                view.phone(),
                view.status(),
                view.emailVerified(),
                view.phoneVerified(),
                view.identityVerified(),
                view.staff(),
                view.roles().stream().sorted().toList(),
                view.invitationPending(),
                view.createdAt());
    }
}
