package com.sobolarent.verification.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Why a staff member revokes or reveals; kept in the audit log. */
record ReasonRequest(
        @Schema(example = "Card unreadable in the photo, ticket SUP-2026-000123") @NotBlank @Size(max = 500)
        String reason) {}
