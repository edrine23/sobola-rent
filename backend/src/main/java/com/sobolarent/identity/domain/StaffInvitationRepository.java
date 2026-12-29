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

public interface StaffInvitationRepository extends JpaRepository<StaffInvitation, UUID> {

    Optional<StaffInvitation> findByTokenHash(String tokenHash);

    /** Locked: two tabs accepting the same link cannot both succeed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from StaffInvitation i where i.tokenHash = :tokenHash")
    Optional<StaffInvitation> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Query("""
            select count(i) > 0 from StaffInvitation i
            where i.userId = :userId and i.endedAt is null and i.expiresAt > :now
            """)
    boolean hasUsable(@Param("userId") UUID userId, @Param("now") Instant now);

    /** Ends the open invitation, if any: only one may be open (uq_staff_invitation_open). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update StaffInvitation i set i.endedAt = :now, i.endReason = :reason
            where i.userId = :userId and i.endedAt is null
            """)
    int endOpen(
            @Param("userId") UUID userId, @Param("reason") StaffInvitation.EndReason reason, @Param("now") Instant now);
}
