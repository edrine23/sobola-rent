package com.sobolarent.legal.web;

import io.swagger.v3.oas.annotations.media.Schema;

/** Only what is sent changes. */
record ConsentsRequest(
        @Schema(example = "true", description = "Omit to leave as it is")
        Boolean marketingEmail,

        @Schema(example = "false", description = "Omit to leave as it is")
        Boolean marketingSms) {}
