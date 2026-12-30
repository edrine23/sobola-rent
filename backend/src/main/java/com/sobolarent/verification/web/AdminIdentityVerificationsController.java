package com.sobolarent.verification.web;

import com.sobolarent.platform.web.PageResponse;
import com.sobolarent.verification.application.ApproveVerification;
import com.sobolarent.verification.application.ClaimNextVerification;
import com.sobolarent.verification.application.ClaimVerification;
import com.sobolarent.verification.application.RejectVerification;
import com.sobolarent.verification.application.RevealIdNumbers;
import com.sobolarent.verification.application.RevokeVerification;
import com.sobolarent.verification.application.ViewVerification;
import com.sobolarent.verification.application.ViewVerificationQueue;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The staff review queue. The permission is checked here; who may act on which row (never your own,
 * only what you claimed) in the use cases. Subjects are always members, so the staff hierarchy does
 * not apply.
 */
@Tag(
        name = "Admin: identity verifications",
        description = "The review queue for national IDs: claim, approve or reject, revoke, reveal a NIN.")
@RestController
@RequestMapping("/api/v1/admin/identity-verifications")
class AdminIdentityVerificationsController {

    private static final String REVIEW_403 = "`FORBIDDEN`: missing `verification:review`.";
    private static final String OWN_403 =
            "`FORBIDDEN`: missing the permission. `CANNOT_REVIEW_OWN_VERIFICATION`: it is your own.";
    private static final String NOT_FOUND = "`VERIFICATION_NOT_FOUND`.";

    private final ViewVerificationQueue queue;
    private final ViewVerification viewVerification;
    private final ClaimVerification claims;
    private final ClaimNextVerification claimNext;
    private final ApproveVerification approve;
    private final RejectVerification reject;
    private final RevokeVerification revoke;
    private final RevealIdNumbers revealIdNumbers;

    AdminIdentityVerificationsController(
            ViewVerificationQueue queue,
            ViewVerification viewVerification,
            ClaimVerification claims,
            ClaimNextVerification claimNext,
            ApproveVerification approve,
            RejectVerification reject,
            RevokeVerification revoke,
            RevealIdNumbers revealIdNumbers) {
        this.queue = queue;
        this.viewVerification = viewVerification;
        this.claims = claims;
        this.claimNext = claimNext;
        this.approve = approve;
        this.reject = reject;
        this.revoke = revoke;
        this.revealIdNumbers = revealIdNumbers;
    }

    @Operation(
            summary = "Queue summary",
            description = "How much is waiting and since when. Needs `verification:review`.")
    @ApiResponse(responseCode = "200", description = "The counts.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = REVIEW_403)
    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('verification:review')")
    QueueSummaryResponse summary() {
        return QueueSummaryResponse.of(queue.summary());
    }

    @Operation(
            summary = "List submissions",
            description = "The open ones (SUBMITTED and IN_REVIEW) oldest first by default, or one `status`. Masked "
                    + "NINs, no photos; `possibleDuplicate` flags a NIN already verified elsewhere. Sort by "
                    + "`submittedAt`. Needs `verification:review`.")
    @ApiResponse(responseCode = "200", description = "A page of submissions.")
    @ApiResponse(responseCode = "400", description = "`REQUEST_INVALID`: an unknown status, sort or page.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = REVIEW_403)
    @GetMapping
    @PreAuthorize("hasAuthority('verification:review')")
    PageResponse<ReviewItemResponse> list(
            @Parameter(description = "SUBMITTED, IN_REVIEW, VERIFIED, REJECTED or REVOKED", example = "VERIFIED")
                    @RequestParam(required = false)
                    String status,
            @Parameter(example = "0") @RequestParam(required = false) Integer page,
            @Parameter(example = "20") @RequestParam(required = false) Integer size,
            @Parameter(example = "submittedAt,asc") @RequestParam(required = false) String sort) {
        return PageResponse.from(queue.list(status, page, size, sort), ReviewItemResponse::of);
    }

    @Operation(
            summary = "One submission",
            description = "Everything an officer needs: the card as typed, the account, other accounts with the same "
                    + "NIN, the automated check, and photo links (for `file:read-sensitive` holders, or while you "
                    + "hold the claim). Every look is audited. Needs `verification:review`.")
    @ApiResponse(responseCode = "200", description = "The submission.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = REVIEW_403)
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('verification:review')")
    ReviewDetailResponse view(@PathVariable UUID id) {
        return ReviewDetailResponse.of(viewVerification.handle(id));
    }

    @Operation(
            summary = "Claim the next submission",
            description = "The one you already hold, else the oldest free one (never your own), claimed for you for "
                    + "30 minutes. Two officers asking together get different ones. Needs `verification:review`.")
    @ApiResponse(responseCode = "200", description = "The submission, claimed by you.")
    @ApiResponse(responseCode = "204", description = "Nothing is waiting.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = REVIEW_403)
    @PostMapping("/next")
    @PreAuthorize("hasAuthority('verification:review')")
    ResponseEntity<ReviewDetailResponse> next() {
        return claimNext
                .handle()
                .map(detail -> ResponseEntity.ok(ReviewDetailResponse.of(detail)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Operation(
            summary = "Claim a submission",
            description = "Take it (or renew your claim) before deciding. A claim lasts 30 minutes; after that anyone "
                    + "may take it over. Needs `verification:review`.")
    @ApiResponse(responseCode = "200", description = "Claimed by you.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = OWN_403)
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @ApiResponse(
            responseCode = "409",
            description = "`VERIFICATION_CLAIMED_BY_ANOTHER`; `VERIFICATION_STATUS_CONFLICT`: already decided.")
    @PostMapping("/{id}/claim")
    @PreAuthorize("hasAuthority('verification:review')")
    ReviewDetailResponse claim(@PathVariable UUID id) {
        return ReviewDetailResponse.of(claims.claim(id));
    }

    @Operation(summary = "Release a claim", description = "Back to the queue, untouched. Needs `verification:review`.")
    @ApiResponse(responseCode = "204", description = "Released.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = REVIEW_403)
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @ApiResponse(responseCode = "409", description = "`VERIFICATION_CLAIM_REQUIRED`: you do not hold it.")
    @DeleteMapping("/{id}/claim")
    @PreAuthorize("hasAuthority('verification:review')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void release(@PathVariable UUID id) {
        claims.release(id);
    }

    @Operation(
            summary = "Approve",
            description = "You must hold the claim. The account becomes identity-verified and takes the names on the "
                    + "card; the member is told by email and SMS. The body is optional. Needs "
                    + "`verification:review`.")
    @ApiResponse(responseCode = "200", description = "VERIFIED.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: a note over 500 characters.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = OWN_403)
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @ApiResponse(
            responseCode = "409",
            description = "`VERIFICATION_CLAIM_REQUIRED`, `VERIFICATION_STATUS_CONFLICT`; `NIN_ALREADY_VERIFIED`: "
                    + "verified on another account, reject it as DUPLICATE.")
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('verification:review')")
    ReviewDetailResponse approve(@PathVariable UUID id, @Valid @RequestBody(required = false) ApproveRequest body) {
        return ReviewDetailResponse.of(approve.handle(id, body == null ? null : body.note()));
    }

    @Operation(
            summary = "Reject",
            description = "You must hold the claim. The member reads the reason and the note (required for OTHER). "
                    + "After DUPLICATE or SUSPECTED_FRAUD they must contact support; otherwise they may submit again. "
                    + "The photos are deleted after 90 days. Needs `verification:review`.")
    @ApiResponse(responseCode = "200", description = "REJECTED.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: no reason, or a note over 500 characters.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = OWN_403)
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @ApiResponse(responseCode = "409", description = "`VERIFICATION_CLAIM_REQUIRED`, `VERIFICATION_STATUS_CONFLICT`.")
    @ApiResponse(responseCode = "422", description = "`REJECTION_NOTE_REQUIRED`: reason OTHER without a note.")
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('verification:review')")
    ReviewDetailResponse reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest body) {
        return ReviewDetailResponse.of(reject.handle(id, body.reason(), body.note()));
    }

    @Operation(
            summary = "Revoke a verified identity",
            description = "When it turns out to be false. The account loses its verified status at once, the member "
                    + "is told, and the photos are kept as evidence for 2 years. A new submission then goes through "
                    + "support. Needs `verification:revoke`.")
    @ApiResponse(responseCode = "200", description = "REVOKED.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: a reason is required.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(
            responseCode = "403",
            description = "`FORBIDDEN`: missing `verification:revoke`. `CANNOT_REVIEW_OWN_VERIFICATION`.")
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @ApiResponse(responseCode = "409", description = "`VERIFICATION_STATUS_CONFLICT`: not VERIFIED.")
    @PostMapping("/{id}/revoke")
    @PreAuthorize("hasAuthority('verification:revoke')")
    ReviewDetailResponse revoke(@PathVariable UUID id, @Valid @RequestBody ReasonRequest body) {
        return ReviewDetailResponse.of(revoke.handle(id, body.reason()));
    }

    @Operation(
            summary = "Reveal the full NIN and card number",
            description = "With a reason; every reveal is audited (who, whose, why). A POST, so it is never cached or "
                    + "prefetched. Needs `nin:read-full`.")
    @ApiResponse(responseCode = "200", description = "The numbers.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: a reason is required.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(
            responseCode = "403",
            description = "`FORBIDDEN`: missing `nin:read-full`. `CANNOT_REVIEW_OWN_VERIFICATION`.")
    @ApiResponse(responseCode = "404", description = NOT_FOUND)
    @PostMapping("/{id}/nin")
    @PreAuthorize("hasAuthority('nin:read-full')")
    ResponseEntity<IdNumbersResponse> revealIdNumbers(@PathVariable UUID id, @Valid @RequestBody ReasonRequest body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(IdNumbersResponse.of(revealIdNumbers.handle(id, body.reason())));
    }
}
