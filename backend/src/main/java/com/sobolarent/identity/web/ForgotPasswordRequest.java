package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** "Forgot password": the email or phone the person signs in with. */
record ForgotPasswordRequest(
        @Schema(example = "0772123456", description = "Email address or Ugandan phone number, in any spelling")
        @NotBlank
        @Size(max = 254)
        String identifier) {}
