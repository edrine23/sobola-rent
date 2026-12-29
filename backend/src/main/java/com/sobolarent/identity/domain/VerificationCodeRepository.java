package com.sobolarent.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, UUID> {

    /** The live (not ended) code, locked: concurrent guesses are counted one by one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from VerificationCode c where c.userId = :userId and c.purpose = :purpose and c.endedAt is null")
    Optional<VerificationCode> findLiveForUpdate(
            @Param("userId") UUID userId, @Param("purpose") VerificationPurpose purpose);

    Optional<VerificationCode> findFirstByUserIdAndPurposeOrderByCreatedAtDesc(
            UUID userId, VerificationPurpose purpose);

    long countByUserIdAndPurposeAndCreatedAtAfter(UUID userId, VerificationPurpose purpose, Instant since);

    long countByChannelAndTargetAndCreatedAtAfter(DeliveryChannel channel, String target, Instant since);

    /** Ends the live code before a new one is issued: only one may be live (uq_verification_code_live). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update VerificationCode c set c.endedAt = :now,
                c.endReason = com.sobolarent.identity.domain.VerificationCode.EndReason.REPLACED
            where c.userId = :userId and c.purpose = :purpose and c.endedAt is null
            """)
    int endLive(@Param("userId") UUID userId, @Param("purpose") VerificationPurpose purpose, @Param("now") Instant now);

    /** Ends every live code sent to this target, whatever its purpose (the number was released). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update VerificationCode c set c.endedAt = :now,
                c.endReason = com.sobolarent.identity.domain.VerificationCode.EndReason.REVOKED
            where c.userId = :userId and c.channel = :channel and c.target = :target and c.endedAt is null
            """)
    int revokeLiveSentTo(
            @Param("userId") UUID userId,
            @Param("channel") DeliveryChannel channel,
            @Param("target") String target,
            @Param("now") Instant now);
}
