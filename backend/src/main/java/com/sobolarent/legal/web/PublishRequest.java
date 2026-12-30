package com.sobolarent.legal.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** How the draft is published. Both optional. */
record PublishRequest(
        @Schema(
                example = "true",
                description = "Everyone must accept it again once it takes effect. Version 1 always is. Default false")
        Boolean material,

        @Schema(
                example = "2027-01-15T00:00:00Z",
                description = "When it takes effect. Default: now, or for a material change the earliest allowed "
                        + "(LEGAL_MATERIAL_NOTICE_DAYS ahead)")
        Instant effectiveAt) {

    boolean isMaterial() {
        return Boolean.TRUE.equals(material);
    }
}
