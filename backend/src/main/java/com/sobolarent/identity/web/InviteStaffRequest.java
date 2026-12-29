package com.sobolarent.identity.web;

import com.sobolarent.identity.application.InviteStaff;
import com.sobolarent.platform.validation.ValidUgandaPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Set;

record InviteStaffRequest(
        @Schema(example = "Grace") @NotBlank @Size(max = 50) String firstName,

        @Schema(example = "Nansubuga") @NotBlank @Size(max = 50)
        String lastName,

        @Schema(example = "grace.nansubuga@sobolarent.com", description = "An organisation address")
        @NotBlank
        @Email
        @Size(max = 254)
        String email,

        @Schema(example = "0701234567", description = "Optional; must not belong to another account") @ValidUgandaPhone
        String phone,

        @Schema(example = "[\"SUPPORT_ADMIN\"]", description = "Staff roles below your own level")
        @NotEmpty
        @Size(max = 10)
        Set<@NotBlank @Size(max = 40) String> roles) {

    InviteStaff.Command toCommand() {
        return new InviteStaff.Command(firstName, lastName, email, phone, roles);
    }
}
