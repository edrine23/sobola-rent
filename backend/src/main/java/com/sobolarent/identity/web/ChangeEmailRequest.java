package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RequestContactChange;
import com.sobolarent.identity.domain.DeliveryChannel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ChangeEmailRequest(
        @Schema(example = "purple-tractor-eats-mangoes", description = "My current password") @NotBlank @Size(max = 200)
        String password,

        @Schema(example = "jane.akello@example.com") @NotBlank @Email @Size(max = 254)
        String newEmail) {

    RequestContactChange.Command toCommand() {
        return new RequestContactChange.Command(DeliveryChannel.EMAIL, password, newEmail);
    }

    @Override
    public String toString() {
        return "ChangeEmailRequest[newEmail=" + newEmail + ", password=***]";
    }
}
