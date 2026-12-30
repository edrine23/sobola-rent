package com.sobolarent.legal.web;

import com.sobolarent.legal.LegalDocumentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** The version I read and accept. */
record AcceptRequest(
        @Schema(example = "TERMS_OF_SERVICE") @NotNull LegalDocumentType type,

        @Schema(example = "3", description = "In force or announced; never an older one") @NotNull @Positive
        Integer version) {}
