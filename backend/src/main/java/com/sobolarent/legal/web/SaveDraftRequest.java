package com.sobolarent.legal.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The draft's whole text: it replaces what was there. */
record SaveDraftRequest(
        @Schema(example = "Terms of Service") @NotBlank @Size(max = 200)
        String title,

        @Schema(example = "## 1. Who we are\nSobola Rent is…", description = "Markdown") @NotBlank @Size(max = 200_000)
        String body,

        @Schema(example = "Clearer refund rules for subscription fees.", description = "Shown to members; optional")
        @Size(max = 1000)
        String summaryOfChanges) {}
