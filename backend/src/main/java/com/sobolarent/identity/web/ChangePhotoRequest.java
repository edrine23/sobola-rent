package com.sobolarent.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** The id of an upload made with purpose PROFILE_PHOTO. */
record ChangePhotoRequest(
        @Schema(example = "0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d") @NotNull
        UUID fileId) {}
