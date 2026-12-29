package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Why a staff member takes an action on an account; kept in the audit log. */
record StaffActionRequest(
        @Schema(example = "Reported fraud, ticket SUP-2026-000123") @NotBlank @Size(max = 500)
        String reason) {}
