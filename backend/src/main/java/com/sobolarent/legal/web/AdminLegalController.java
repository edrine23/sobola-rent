package com.sobolarent.legal.web;

import com.sobolarent.legal.application.EditLegalDraft;
import com.sobolarent.legal.application.PublishLegalDocument;
import com.sobolarent.legal.application.ViewLegalRecords;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Staff: drafting and publishing documents (legal:manage), and one person's records (user:read). */
@Tag(name = "Admin: legal", description = "Draft and publish legal documents; read a person's acceptances.")
@RestController
class AdminLegalController {

    private static final String MANAGE_403 = "`FORBIDDEN`: missing `legal:manage`.";
    private static final String NO_DOCUMENT = "`LEGAL_DOCUMENT_NOT_FOUND`: no such document.";

    private final EditLegalDraft drafts;
    private final PublishLegalDocument publish;
    private final ViewLegalRecords records;

    AdminLegalController(EditLegalDraft drafts, PublishLegalDocument publish, ViewLegalRecords records) {
        this.drafts = drafts;
        this.publish = publish;
        this.records = records;
    }

    @Operation(summary = "The draft", description = "The one draft of a document. Needs `legal:manage`.")
    @ApiResponse(responseCode = "200", description = "The draft.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = MANAGE_403)
    @ApiResponse(responseCode = "404", description = "`LEGAL_DRAFT_NOT_FOUND`, or " + NO_DOCUMENT)
    @GetMapping("/api/v1/admin/legal/{slug}/draft")
    @PreAuthorize("hasAuthority('legal:manage')")
    LegalDraftResponse draft(@PathVariable String slug) {
        return LegalDraftResponse.of(drafts.view(slug));
    }

    @Operation(
            summary = "Save the draft",
            description = "Creates the draft or replaces its whole text. Published versions are never edited: the "
                    + "draft becomes the next version. Audited. Needs `legal:manage`.")
    @ApiResponse(responseCode = "200", description = "The draft as saved.")
    @ApiResponse(
            responseCode = "400",
            description = "`VALIDATION_FAILED`: no title or body, or over 200 / 200,000 / 1,000 characters.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = MANAGE_403)
    @ApiResponse(responseCode = "404", description = NO_DOCUMENT)
    @PutMapping("/api/v1/admin/legal/{slug}/draft")
    @PreAuthorize("hasAuthority('legal:manage')")
    LegalDraftResponse saveDraft(@PathVariable String slug, @Valid @RequestBody SaveDraftRequest body) {
        return LegalDraftResponse.of(drafts.save(slug, body.title(), body.body(), body.summaryOfChanges()));
    }

    @Operation(summary = "Discard the draft", description = "Audited. Needs `legal:manage`.")
    @ApiResponse(responseCode = "204", description = "Discarded.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = MANAGE_403)
    @ApiResponse(responseCode = "404", description = "`LEGAL_DRAFT_NOT_FOUND`, or " + NO_DOCUMENT)
    @DeleteMapping("/api/v1/admin/legal/{slug}/draft")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('legal:manage')")
    void discardDraft(@PathVariable String slug) {
        drafts.discard(slug);
    }

    @Operation(
            summary = "Publish the draft",
            description = "The draft becomes the next version and never changes again. A minor change asks nobody "
                    + "again. A material one takes effect no sooner than `LEGAL_MATERIAL_NOTICE_DAYS` (14) ahead; "
                    + "every member is emailed meanwhile, and from that date members who have not accepted it get "
                    + "403 `TERMS_ACCEPTANCE_REQUIRED`. Version 1 is always material and may take effect at once. "
                    + "Audited with the text's hash. Needs `legal:manage`.")
    @ApiResponse(responseCode = "201", description = "Published.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = MANAGE_403)
    @ApiResponse(responseCode = "404", description = "`LEGAL_DRAFT_NOT_FOUND`: nothing to publish, or " + NO_DOCUMENT)
    @ApiResponse(
            responseCode = "422",
            description = "`LEGAL_EFFECTIVE_DATE_TOO_SOON` (a material change needs the notice period) or "
                    + "`LEGAL_EFFECTIVE_DATE_IN_PAST`.")
    @PostMapping("/api/v1/admin/legal/{slug}/draft/publish")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('legal:manage')")
    LegalDocumentResponse publish(@PathVariable String slug, @RequestBody(required = false) PublishRequest body) {
        PublishRequest request = body == null ? new PublishRequest(null, null) : body;
        return LegalDocumentResponse.of(publish.handle(slug, request.isMaterial(), request.effectiveAt()));
    }

    @Operation(
            summary = "A person's acceptances and consents",
            description = "Every acceptance (with the text's hash, source, address and platform) and every consent "
                    + "decision, newest first: for a dispute or a data request. Audited. Needs `user:read`.")
    @ApiResponse(responseCode = "200", description = "The records.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = "`FORBIDDEN`: missing `user:read`.")
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @GetMapping("/api/v1/admin/users/{userId}/legal")
    @PreAuthorize("hasAuthority('user:read')")
    UserLegalRecordsResponse userRecords(@PathVariable UUID userId) {
        return UserLegalRecordsResponse.of(records.handle(userId));
    }
}
