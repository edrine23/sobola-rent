package com.sobolarent.verification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One identity submission and its review. The NIN and card number arrive here already sealed: this
 * entity never sees them in clear.
 *
 * <p>Every transition checks the current state and returns false when it does not apply, so the
 * use case decides which error to answer. {@code @Version} turns two officers acting on the same row
 * at the same moment into a conflict instead of a silent overwrite.
 */
@Getter
@Entity
@Table(name = "identity_verification")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdentityVerification {

    /** The record type its files are attached to (files module). */
    public static final String RECORD_TYPE = "IDENTITY_VERIFICATION";

    /** How the NIN is stored: sealed, a blind index, and the masked form for display. */
    public record SealedNin(byte[] encrypted, String hash, String masked) {}

    /** How the card number is stored: sealed, and the masked form for display. */
    public record SealedCardNumber(byte[] encrypted, String masked) {}

    /** The card as the member typed it, already cleaned. */
    public record CardDetails(String surname, String givenNames, LocalDate dateOfBirth) {}

    /** The three uploads: the card's front, its back, and a selfie holding it. */
    public record Photos(UUID frontFileId, UUID backFileId, UUID selfieFileId) {}

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, updatable = false)
    private DocumentType documentType;

    @Column(name = "nin_encrypted", nullable = false, updatable = false)
    private byte[] ninEncrypted;

    @Column(name = "nin_hash", nullable = false, updatable = false, columnDefinition = "bpchar(64)")
    private String ninHash;

    @Column(name = "nin_masked", nullable = false, updatable = false)
    private String ninMasked;

    @Column(name = "card_number_encrypted", nullable = false, updatable = false)
    private byte[] cardNumberEncrypted;

    @Column(name = "card_number_masked", nullable = false, updatable = false)
    private String cardNumberMasked;

    @Column(name = "surname", nullable = false, updatable = false)
    private String surname;

    @Column(name = "given_names", nullable = false, updatable = false)
    private String givenNames;

    @Column(name = "date_of_birth", nullable = false, updatable = false)
    private LocalDate dateOfBirth;

    @Column(name = "front_file_id", nullable = false, updatable = false)
    private UUID frontFileId;

    @Column(name = "back_file_id", nullable = false, updatable = false)
    private UUID backFileId;

    @Column(name = "selfie_file_id", nullable = false, updatable = false)
    private UUID selfieFileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private VerificationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "data_match", nullable = false)
    private CheckResult dataMatch;

    @Enumerated(EnumType.STRING)
    @Column(name = "face_match", nullable = false)
    private CheckResult faceMatch;

    @Column(name = "check_provider")
    private String checkProvider;

    @Column(name = "check_reference")
    private String checkReference;

    @Column(name = "check_detail")
    private String checkDetail;

    @Column(name = "check_attempts", nullable = false)
    private int checkAttempts;

    @Column(name = "checked_at")
    private Instant checkedAt;

    @Column(name = "duplicate_of_user_id", updatable = false)
    private UUID duplicateOfUserId;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    @Column(name = "claimed_by")
    private UUID claimedBy;

    @Column(name = "claimed_until")
    private Instant claimedUntil;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_reason")
    private RejectionReason rejectionReason;

    @Column(name = "decision_note")
    private String decisionNote;

    @Column(name = "revoked_by")
    private UUID revokedBy;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoke_reason")
    private String revokeReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * A new submission, waiting for review.
     *
     * @param duplicateOfUserId the account on which this NIN is already verified; null when none
     * @param checkWanted an automated checker is configured: the background job will ask it
     */
    public IdentityVerification(
            UUID id,
            UUID userId,
            DocumentType documentType,
            SealedNin nin,
            SealedCardNumber cardNumber,
            CardDetails card,
            Photos photos,
            UUID duplicateOfUserId,
            boolean checkWanted,
            Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.documentType = Objects.requireNonNull(documentType, "documentType");
        this.ninEncrypted = nin.encrypted();
        this.ninHash = nin.hash();
        this.ninMasked = nin.masked();
        this.cardNumberEncrypted = cardNumber.encrypted();
        this.cardNumberMasked = cardNumber.masked();
        this.surname = Objects.requireNonNull(card.surname(), "surname");
        this.givenNames = Objects.requireNonNull(card.givenNames(), "givenNames");
        this.dateOfBirth = Objects.requireNonNull(card.dateOfBirth(), "dateOfBirth");
        this.frontFileId = Objects.requireNonNull(photos.frontFileId(), "frontFileId");
        this.backFileId = Objects.requireNonNull(photos.backFileId(), "backFileId");
        this.selfieFileId = Objects.requireNonNull(photos.selfieFileId(), "selfieFileId");
        this.duplicateOfUserId = duplicateOfUserId;
        this.dataMatch = checkWanted ? CheckResult.PENDING : CheckResult.NOT_CHECKED;
        this.faceMatch = dataMatch;
        this.status = VerificationStatus.SUBMITTED;
        this.submittedAt = Objects.requireNonNull(now, "now");
        this.createdAt = now;
        this.updatedAt = now;
    }

    // ----- claims -----

    /** The claim is held by {@code officerId} and has not run out. */
    public boolean isClaimedBy(UUID officerId, Instant now) {
        return status == VerificationStatus.IN_REVIEW && officerId.equals(claimedBy) && claimedUntil.isAfter(now);
    }

    /** Someone else holds a claim that has not run out. */
    public boolean isClaimedByAnotherOfficer(UUID officerId, Instant now) {
        return status == VerificationStatus.IN_REVIEW && !officerId.equals(claimedBy) && claimedUntil.isAfter(now);
    }

    /**
     * Take (or renew) the claim: allowed on a SUBMITTED row, a row this officer already holds, or a
     * row whose claim ran out.
     *
     * @return false when it is decided or someone else holds it
     */
    public boolean claim(UUID officerId, Instant now, Duration lease) {
        if (!status.isOpen() || isClaimedByAnotherOfficer(officerId, now)) {
            return false;
        }
        status = VerificationStatus.IN_REVIEW;
        claimedBy = officerId;
        claimedUntil = now.plus(lease);
        updatedAt = now;
        return true;
    }

    /** Give it back to the queue. @return false when this officer does not hold it */
    public boolean release(UUID officerId, Instant now) {
        if (!isClaimedBy(officerId, now)) {
            return false;
        }
        status = VerificationStatus.SUBMITTED;
        claimedBy = null;
        claimedUntil = null;
        updatedAt = now;
        return true;
    }

    // ----- decisions, only by the officer holding the claim -----

    public boolean approve(UUID officerId, Instant now, String note) {
        if (!isClaimedBy(officerId, now)) {
            return false;
        }
        status = VerificationStatus.VERIFIED;
        decide(officerId, now, note);
        return true;
    }

    public boolean reject(UUID officerId, Instant now, RejectionReason reason, String note) {
        if (!isClaimedBy(officerId, now)) {
            return false;
        }
        status = VerificationStatus.REJECTED;
        rejectionReason = Objects.requireNonNull(reason, "reason");
        decide(officerId, now, note);
        return true;
    }

    /** VERIFIED to REVOKED: found to be false after approval. @return false when not VERIFIED */
    public boolean revoke(UUID staffId, Instant now, String reason) {
        if (status != VerificationStatus.VERIFIED) {
            return false;
        }
        status = VerificationStatus.REVOKED;
        revokedBy = Objects.requireNonNull(staffId, "staffId");
        revokedAt = Objects.requireNonNull(now, "now");
        revokeReason = Objects.requireNonNull(reason, "reason");
        updatedAt = now;
        return true;
    }

    private void decide(UUID officerId, Instant now, String note) {
        decidedBy = officerId;
        decidedAt = now;
        decisionNote = note;
        claimedBy = null;
        claimedUntil = null;
        updatedAt = now;
    }

    /** Whether a new submission may follow this one without going through support. */
    public boolean allowsResubmission() {
        return switch (status) {
            case REJECTED -> !rejectionReason.blocksResubmission();
            case REVOKED -> false;
            default -> true;
        };
    }

    // ----- the automated check (ADR 0004) -----

    /** The background job still has something to ask the checker. */
    public boolean needsCheck() {
        return dataMatch == CheckResult.PENDING || faceMatch == CheckResult.PENDING;
    }

    /**
     * The checker answered. A PENDING result means "ask again later" (the provider works
     * asynchronously); {@code reference} is kept so the next attempt asks about the same request.
     */
    public void recordCheck(
            String provider, CheckResult data, CheckResult face, String reference, String detail, Instant now) {
        checkProvider = provider;
        dataMatch = Objects.requireNonNull(data, "data");
        faceMatch = Objects.requireNonNull(face, "face");
        if (reference != null) {
            checkReference = reference;
        }
        checkDetail = detail;
        checkAttempts++;
        checkedAt = needsCheck() ? null : now;
        updatedAt = now;
    }

    /**
     * The checker failed (timeout, provider error). After {@code maxAttempts} the open results
     * become ERROR and the officer reviews by eye.
     */
    public void checkFailed(String provider, String detail, int maxAttempts, Instant now) {
        checkProvider = provider;
        checkDetail = detail;
        checkAttempts++;
        if (checkAttempts >= maxAttempts) {
            dataMatch = dataMatch == CheckResult.PENDING ? CheckResult.ERROR : dataMatch;
            faceMatch = faceMatch == CheckResult.PENDING ? CheckResult.ERROR : faceMatch;
            checkedAt = now;
        }
        updatedAt = now;
    }

    /** The three photos, for attaching and retention. */
    public List<UUID> fileIds() {
        return List.of(frontFileId, backFileId, selfieFileId);
    }
}
