package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ChangePassword;
import com.sobolarent.platform.validation.StrongPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ChangePasswordRequest(
        @Schema(example = "purple-tractor-eats-mangoes") @NotBlank @Size(max = 200)
        String currentPassword,

        @Schema(example = "green-bananas-under-rain") @NotBlank @StrongPassword
        String newPassword) {

    ChangePassword.Command toCommand() {
        return new ChangePassword.Command(currentPassword, newPassword);
    }

    @Override
    public String toString() {
        return "ChangePasswordRequest[***]";
    }
}
