package com.sobolarent.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /**
     * Locks the presented token's row ({@code SELECT ... FOR UPDATE}): two refreshes with the same
     * token queue instead of racing, so exactly one of them rotates it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Live (current, unexpired, unrevoked) tokens of a user, oldest first. */
    @Query("""
            select t from RefreshToken t
            where t.userId = :userId and t.revokedAt is null and t.rotatedAt is null and t.expiresAt > :now
            order by t.issuedAt""")
    List<RefreshToken> findLiveByUser(@Param("userId") UUID userId, @Param("now") Instant now);

    boolean existsByFamilyIdAndUserIdAndRevokedAtIsNull(UUID familyId, UUID userId);

    /** Ends a session: every token of the family that is not already revoked. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.revokedReason = :reason
            where t.familyId = :familyId and t.revokedAt is null""")
    int revokeFamily(
            @Param("familyId") UUID familyId,
            @Param("now") Instant now,
            @Param("reason") RefreshToken.RevokedReason reason);

    /** Ends every session of a user. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.revokedReason = :reason
            where t.userId = :userId and t.revokedAt is null""")
    int revokeAllOfUser(
            @Param("userId") UUID userId,
            @Param("now") Instant now,
            @Param("reason") RefreshToken.RevokedReason reason);
}
