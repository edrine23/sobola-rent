package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RegisterMember;
import com.sobolarent.platform.validation.StrongPassword;
import com.sobolarent.platform.validation.ValidUgandaPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

record RegisterRequest(
        @Schema(example = "Jane") @NotBlank @Size(max = 50) String firstName,

        @Schema(example = "Akello") @NotBlank @Size(max = 50)
        String lastName,

        @Schema(example = "jane.akello@example.com") @NotBlank @Email @Size(max = 254)
        String email,

        @Schema(example = "0772123456", description = "Ugandan mobile, any spelling: 0772…, +256772…")
        @NotBlank
        @ValidUgandaPhone
        String phone,

        @Schema(example = "purple-tractor-eats-mangoes", description = "12+ characters, not a common password")
        @NotBlank
        @StrongPassword
        String password,

        @Schema(
                example = "1",
                description = "The Terms of Service version shown to the person: `version` from "
                        + "`GET /legal/terms-of-service/current`")
        @NotNull
        @Positive
        Integer termsVersion,

        @Schema(
                example = "1",
                description = "The Privacy Notice version shown to the person: `version` from "
                        + "`GET /legal/privacy-notice/current`")
        @NotNull
        @Positive
        Integer privacyVersion) {

    RegisterMember.Command toCommand() {
        return new RegisterMember.Command(firstName, lastName, email, phone, password, termsVersion, privacyVersion);
    }

    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", password=***]";
    }
}
