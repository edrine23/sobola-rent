package com.sobolarent.legal.web;

import com.sobolarent.legal.application.ViewLegalDocument;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The documents themselves: anyone may read them, before signing up too (public). */
@Tag(
        name = "Legal documents",
        description = "Terms of Service, Privacy Notice, Landlord Agreement and Subscription Terms. Slugs: "
                + "`terms-of-service`, `privacy-notice`, `landlord-agreement`, `subscription-terms`.")
@RestController
@RequestMapping("/api/v1/legal/{slug}")
class LegalDocumentsController {

    private static final String NOT_FOUND = "`LEGAL_DOCUMENT_NOT_FOUND`: no such document, or none published.";

    private final ViewLegalDocument view;

    LegalDocumentsController(ViewLegalDocument view) {
        this.view = view;
    }

    @Operation(
            summary = "The version in force",
            description = "Show `title` and `body` (Markdown) before sign-up and send `version` with it. `upcoming` "
                    + "is the next version when one is announced. Public; cached 5 minutes.")
    @ApiResponse(responseCode = "200", description = "The version in force.")
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @GetMapping("/current")
    ResponseEntity<LegalDocumentResponse> current(@PathVariable String slug) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(LegalDocumentResponse.of(view.current(slug)));
    }

    @Operation(
            summary = "Every published version",
            description = "Newest first, announced ones included, without the text. Public; cached 5 minutes.")
    @ApiResponse(responseCode = "200", description = "The history; empty when nothing is published.")
    @ApiResponse(responseCode = "404", description = "`LEGAL_DOCUMENT_NOT_FOUND`: no such document.")
    @GetMapping("/versions")
    ResponseEntity<List<VersionSummaryResponse>> versions(@PathVariable String slug) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(view.history(slug).stream()
                        .map(VersionSummaryResponse::of)
                        .toList());
    }

    @Operation(
            summary = "One published version",
            description = "A published version never changes, so it is cached for a day. Public.")
    @ApiResponse(responseCode = "200", description = "That version.")
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @GetMapping("/versions/{version}")
    ResponseEntity<LegalDocumentResponse> version(@PathVariable String slug, @PathVariable int version) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
                .body(LegalDocumentResponse.of(view.version(slug, version)));
    }
}
