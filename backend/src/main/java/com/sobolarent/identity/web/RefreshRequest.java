package com.sobolarent.identity.web;

import jakarta.validation.constraints.Size;

/** Mobile apps send the refresh token in the body; the web app sends it as a cookie instead. */
record RefreshRequest(@Size(max = 100) String refreshToken) {

    @Override
    public String toString() {
        return "RefreshRequest[refreshToken=***]";
    }
}
