package com.sobolarent.verification.web;

import com.sobolarent.verification.domain.RejectionReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A rejection: the member reads the reason and the note. */
record RejectRequest(
        @Schema(example = "NAME_MISMATCH") @NotNull RejectionReason reason,

        @Schema(example = "Use the names exactly as printed on the card", description = "Required for OTHER")
        @Size(max = 500)
        String note) {}
