package com.sobolarent.files.web;

import com.sobolarent.files.FileLinks;
import com.sobolarent.files.application.FileView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** An uploaded file and, once it is READY, the links to show it. */
record FileResponse(
        UUID id,
        @Schema(example = "PROFILE_PHOTO") String purpose,

        @Schema(
                example = "READY",
                allowableValues = {"READY", "PENDING_SCAN"},
                description = "PENDING_SCAN: the virus scanner was busy; ask again in a minute")
        String status,

        @Schema(example = "image/jpeg", description = "Of what is stored: images are always re-encoded as JPEG")
        String contentType,

        @Schema(example = "183422", description = "Every stored variant together")
        long sizeBytes,

        @Schema(example = "1600", description = "Images only")
        Integer width,

        @Schema(example = "1200", description = "Images only")
        Integer height,

        @Schema(example = "me.jpg") String originalName,

        @Schema(description = "Used by a record; an unused upload is deleted after 24 hours")
        boolean attached,

        Instant createdAt,
        @Schema(description = "Null until READY") LinksResponse links) {

    static FileResponse of(FileView view) {
        return new FileResponse(
                view.id(),
                view.purpose(),
                view.status(),
                view.contentType(),
                view.sizeBytes(),
                view.width(),
                view.height(),
                view.originalName(),
                view.attached(),
                view.createdAt(),
                LinksResponse.of(view.links()));
    }

    /** Links that work directly in {@code <img src>} after the API origin. */
    record LinksResponse(
            @Schema(example = "/api/v1/files/0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d/content?v=main&exp=1767000300&sig=…")
            String url,

            @Schema(
                    example = "/api/v1/files/0193f0a2-7c1e-7d3a-9b2c-5e8f1a2b3c4d/content?v=thumb&exp=1767000300&sig=…",
                    description = "Null for PDFs")
            String thumbnailUrl,

            @Schema(description = "When private links stop working; null for public files")
            Instant expiresAt) {

        static LinksResponse of(FileLinks links) {
            return links == null ? null : new LinksResponse(links.url(), links.thumbnailUrl(), links.expiresAt());
        }
    }
}
