package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** The complete new set of roles (not a change list), and why, for the audit log. */
record ChangeStaffRolesRequest(
        @Schema(example = "[\"SUPPORT_ADMIN\", \"FINANCE_ADMIN\"]") @NotEmpty @Size(max = 10)
        Set<@NotBlank @Size(max = 40) String> roles,

        @Schema(example = "Covers finance during the audit") @NotBlank @Size(max = 500)
        String reason) {}
