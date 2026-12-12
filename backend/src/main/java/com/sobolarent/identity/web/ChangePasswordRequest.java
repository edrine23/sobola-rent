package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ChangePassword;
import com.sobolarent.platform.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ChangePasswordRequest(
        @NotBlank @Size(max = 200) String currentPassword,
        @NotBlank @StrongPassword String newPassword) {

    ChangePassword.Command toCommand() {
        return new ChangePassword.Command(currentPassword, newPassword);
    }

    @Override
    public String toString() {
        return "ChangePasswordRequest[***]";
    }
}
