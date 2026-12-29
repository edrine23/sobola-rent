package com.sobolarent.identity.web;

import com.sobolarent.files.FileLinks;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Links to a profile photo; private, so they expire (fetch {@code /me} again for fresh ones). */
record PhotoResponse(
        @Schema(example = "/api/v1/files/0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d/content?v=main&exp=1767000300&sig=…")
        String url,

        @Schema(example = "/api/v1/files/0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d/content?v=thumb&exp=1767000300&sig=…")
        String thumbnailUrl,

        Instant expiresAt) {

    static PhotoResponse of(FileLinks links) {
        return links == null ? null : new PhotoResponse(links.url(), links.thumbnailUrl(), links.expiresAt());
    }
}
