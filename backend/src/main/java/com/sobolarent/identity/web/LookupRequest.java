package com.sobolarent.identity.web;

import com.sobolarent.identity.application.LookUpAccount;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** Exactly one of the three. A POST, so emails and phone numbers never sit in URLs and proxy logs. */
record LookupRequest(
        @Schema(example = "SBL-7K3M-9QX2", description = "Any case; dashes optional") @Size(max = 20)
        String sobolaId,

        @Schema(example = "jane.akello@example.com") @Size(max = 254)
        String email,

        @Schema(example = "0772123456", description = "Any spelling") @Size(max = 20)
        String phone) {

    LookUpAccount.Command toCommand() {
        return new LookUpAccount.Command(sobolaId, email, phone);
    }
}
