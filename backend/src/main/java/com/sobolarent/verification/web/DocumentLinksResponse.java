package com.sobolarent.verification.web;

import com.sobolarent.files.FileLinks;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Links to one ID photo; private, so they expire (fetch the submission again for fresh ones). */
record DocumentLinksResponse(
        @Schema(example = "/api/v1/files/0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d/content?v=main&exp=1767000300&sig=…")
        String url,

        @Schema(
                example = "/api/v1/files/0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d/content?v=thumb&exp=1767000300&sig=…",
                description = "Null for a PDF")
        String thumbnailUrl,

        @Schema(example = "2026-12-30T10:05:00Z") Instant expiresAt) {

    static DocumentLinksResponse of(FileLinks links) {
        return links == null ? null : new DocumentLinksResponse(links.url(), links.thumbnailUrl(), links.expiresAt());
    }
}
