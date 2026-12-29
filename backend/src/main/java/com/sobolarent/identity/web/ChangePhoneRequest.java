package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RequestContactChange;
import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.platform.validation.ValidUgandaPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record ChangePhoneRequest(
        @Schema(example = "purple-tractor-eats-mangoes", description = "My current password") @NotBlank @Size(max = 200)
        String password,

        @Schema(example = "0701234567", description = "A Ugandan mobile number, in any spelling")
        @NotBlank
        @ValidUgandaPhone
        String newPhone) {

    RequestContactChange.Command toCommand() {
        return new RequestContactChange.Command(DeliveryChannel.SMS, password, newPhone);
    }

    @Override
    public String toString() {
        return "ChangePhoneRequest[newPhone=" + newPhone + ", password=***]";
    }
}
