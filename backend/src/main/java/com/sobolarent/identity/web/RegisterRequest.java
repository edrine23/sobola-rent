package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RegisterMember;
import com.sobolarent.platform.validation.StrongPassword;
import com.sobolarent.platform.validation.ValidUgandaPhone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record RegisterRequest(
        @NotBlank @Size(max = 50) String firstName,
        @NotBlank @Size(max = 50) String lastName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @ValidUgandaPhone String phone,
        @NotBlank @StrongPassword String password) {

    RegisterMember.Command toCommand() {
        return new RegisterMember.Command(firstName, lastName, email, phone, password);
    }

    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", password=***]";
    }
}
