package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** A 6-digit code as received by email or SMS. A malformed one is a 400 and costs no try. */
record CodeRequest(
        @Schema(example = "482913", description = "The 6-digit code that was sent")
        @NotBlank
        @Pattern(regexp = "\\d{6}", message = "must be the 6-digit code")
        String code) {

    @Override
    public String toString() {
        return "CodeRequest[code=***]";
    }
}
