package com.sobolarent.verification.web;

import com.sobolarent.platform.validation.ValidNin;
import com.sobolarent.verification.application.SubmitIdentityVerification;
import com.sobolarent.verification.domain.DocumentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/** The card as printed, and three uploads made with {@code purpose=KYC_DOCUMENT}. */
record SubmitVerificationRequest(
        @Schema(example = "NATIONAL_ID", description = "Optional; NATIONAL_ID is the only one for now")
        DocumentType documentType,

        @Schema(example = "CM95012345ABCD", description = "National Identification Number, any case")
        @NotBlank
        @ValidNin
        String nin,

        @Schema(example = "012345678", description = "The 9-digit card number printed on the card")
        @NotBlank
        @Pattern(regexp = "\\s*\\d{9}\\s*", message = "{validation.national-id-card-number}")
        String cardNumber,

        @Schema(example = "OKELLO") @NotBlank @Size(max = 50)
        String surname,

        @Schema(example = "Jane Mary") @NotBlank @Size(max = 50)
        String givenNames,

        @Schema(example = "1995-03-14") @NotNull LocalDate dateOfBirth,

        @Schema(example = "0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d", description = "The card's front") @NotNull
        UUID frontFileId,

        @Schema(example = "0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4e", description = "The card's back") @NotNull
        UUID backFileId,

        @Schema(example = "0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4f", description = "A selfie holding the card") @NotNull
        UUID selfieFileId) {

    SubmitIdentityVerification.Command toCommand() {
        return new SubmitIdentityVerification.Command(
                documentType,
                nin,
                cardNumber.strip(),
                surname,
                givenNames,
                dateOfBirth,
                frontFileId,
                backFileId,
                selfieFileId);
    }

    @Override
    public String toString() {
        return "SubmitVerificationRequest[nin=***, cardNumber=***, surname=" + surname + "]";
    }
}
