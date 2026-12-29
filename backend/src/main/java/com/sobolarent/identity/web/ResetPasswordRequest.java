package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ResetPassword;
import com.sobolarent.platform.validation.StrongPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record ResetPasswordRequest(
        @Schema(example = "0772123456", description = "The same email or phone the code was asked for")
        @NotBlank
        @Size(max = 254)
        String identifier,

        @Schema(example = "482913") @NotBlank @Pattern(regexp = "\\d{6}", message = "must be the 6-digit code")
        String code,

        @Schema(example = "green-bananas-under-rain") @NotBlank @StrongPassword
        String newPassword) {

    ResetPassword.Command toCommand() {
        return new ResetPassword.Command(identifier, code, newPassword);
    }

    @Override
    public String toString() {
        return "ResetPasswordRequest[identifier=" + identifier + ", code=***, newPassword=***]";
    }
}
