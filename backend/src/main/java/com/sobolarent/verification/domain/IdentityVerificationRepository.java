package com.sobolarent.verification.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdentityVerificationRepository extends JpaRepository<IdentityVerification, UUID> {

    /** The member's latest submission: what {@code /me/identity-verification} shows. */
    Optional<IdentityVerification> findFirstByUserIdOrderBySubmittedAtDesc(UUID userId);

    Optional<IdentityVerification> findByUserIdAndStatus(UUID userId, VerificationStatus status);

    boolean existsByUserIdAndStatusIn(UUID userId, Collection<VerificationStatus> statuses);

    /** Submissions in the window, for the 5-in-30-days limit. */
    long countByUserIdAndSubmittedAtAfter(UUID userId, Instant after);

    long countByUserIdAndSubmittedAtBefore(UUID userId, Instant before);

    /** The oldest submission in the window: when the limit lifts again. */
    Optional<IdentityVerification> findFirstByUserIdAndSubmittedAtAfterOrderBySubmittedAtAsc(
            UUID userId, Instant after);

    /** Every submission with this NIN on another account, newest first (what the officer sees). */
    @Query("select v from IdentityVerification v where v.ninHash = :ninHash and v.userId <> :userId "
            + "order by v.submittedAt desc")
    List<IdentityVerification> findSameNinElsewhere(@Param("ninHash") String ninHash, @Param("userId") UUID userId);

    /** The account on which this NIN is verified now, if any. */
    @Query("select v.userId from IdentityVerification v where v.ninHash = :ninHash "
            + "and v.status = com.sobolarent.verification.domain.VerificationStatus.VERIFIED")
    Optional<UUID> findVerifiedOwner(@Param("ninHash") String ninHash);

    Page<IdentityVerification> findByStatusIn(Collection<VerificationStatus> statuses, Pageable pageable);

    long countByStatus(VerificationStatus status);

    @Query("select min(v.submittedAt) from IdentityVerification v where v.status in "
            + "(com.sobolarent.verification.domain.VerificationStatus.SUBMITTED, "
            + "com.sobolarent.verification.domain.VerificationStatus.IN_REVIEW)")
    Optional<Instant> oldestOpenSubmittedAt();

    /**
     * "Give me the next one": the oldest open row that nobody holds (or whose claim ran out), not
     * the officer's own, locked for this transaction. SKIP LOCKED: two officers asking at the same
     * moment get two different rows instead of waiting for each other.
     */
    @Query(value = """
                    SELECT id FROM identity_verification
                     WHERE user_id <> :officerId
                       AND (status = 'SUBMITTED' OR (status = 'IN_REVIEW' AND claimed_until <= :now))
                     ORDER BY submitted_at
                     LIMIT 1
                     FOR UPDATE SKIP LOCKED
                    """, nativeQuery = true)
    Optional<UUID> lockNextAvailable(@Param("officerId") UUID officerId, @Param("now") Instant now);

    /** The officer's own live claims, oldest first: "next" hands those back first. */
    @Query("select v from IdentityVerification v where v.claimedBy = :officerId "
            + "and v.status = com.sobolarent.verification.domain.VerificationStatus.IN_REVIEW "
            + "and v.claimedUntil > :now order by v.submittedAt")
    List<IdentityVerification> findLiveClaims(@Param("officerId") UUID officerId, @Param("now") Instant now);

    /** Submissions the background job still has to check, oldest first. */
    @Query("select v.id from IdentityVerification v where "
            + "v.dataMatch = com.sobolarent.verification.domain.CheckResult.PENDING "
            + "or v.faceMatch = com.sobolarent.verification.domain.CheckResult.PENDING order by v.submittedAt")
    List<UUID> findNeedingCheck(Limit limit);
}
