package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code identifier}: an email address or a Ugandan phone number, in any common spelling. */
record LoginRequest(
        @Schema(example = "jane.akello@example.com", description = "Email or Ugandan phone") @NotBlank @Size(max = 254)
        String identifier,

        @Schema(example = "purple-tractor-eats-mangoes") @NotBlank @Size(max = 200)
        String password) {

    @Override
    public String toString() {
        return "LoginRequest[identifier=" + identifier + ", password=***]";
    }
}
