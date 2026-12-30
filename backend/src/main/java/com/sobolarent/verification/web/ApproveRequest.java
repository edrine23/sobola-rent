package com.sobolarent.verification.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** An approval; the body is optional. */
record ApproveRequest(
        @Schema(example = "Card clear, names and date of birth match", description = "Kept for staff") @Size(max = 500)
        String note) {}
