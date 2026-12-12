package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** Mobile apps send the refresh token in the body; the web app sends it as a cookie instead. */
record RefreshRequest(
        @Schema(description = "Mobile apps only; the web app sends no body (cookie).") @Size(max = 100)
        String refreshToken) {

    @Override
    public String toString() {
        return "RefreshRequest[refreshToken=***]";
    }
}
