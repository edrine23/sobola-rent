package com.sobolarent.files.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Every query says whether it wants live files only: deleted rows stay as history. */
public interface StoredFileRepository extends JpaRepository<StoredFile, UUID> {

    @Query("select f from StoredFile f where f.id = :id and f.deletedAt is null")
    Optional<StoredFile> findLive(@Param("id") UUID id);

    @Query("select count(f) from StoredFile f where f.ownerUserId = :owner and f.createdAt > :since")
    long countUploadedSince(@Param("owner") UUID ownerUserId, @Param("since") Instant since);

    /** What this person's live files take up, every variant counted. */
    @Query("select coalesce(sum(f.storedBytes), 0) from StoredFile f where f.ownerUserId = :owner "
            + "and f.deletedAt is null")
    long storedBytesOf(@Param("owner") UUID ownerUserId);

    /** Never attached since {@code before}, past retention, or stuck while storing: deleted now. */
    @Modifying(clearAutomatically = true)
    @Query("update StoredFile f set f.deletedAt = :now, f.publicFile = false, f.updatedAt = :now "
            + "where f.deletedAt is null and ((f.attachedAt is null and f.createdAt < :unattachedBefore) "
            + "or f.retainUntil < :now "
            + "or (f.status = com.sobolarent.files.domain.StoredFile.Status.STORING and f.createdAt < :storingBefore))")
    int deleteAbandoned(
            @Param("now") Instant now,
            @Param("unattachedBefore") Instant unattachedBefore,
            @Param("storingBefore") Instant storingBefore);

    @Query("select f.id from StoredFile f where f.status = com.sobolarent.files.domain.StoredFile.Status.PENDING_SCAN "
            + "and f.deletedAt is null order by f.createdAt")
    List<UUID> findPendingScan(Limit limit);

    @Query("select f from StoredFile f where f.deletedAt is not null and f.purgedAt is null order by f.deletedAt")
    List<StoredFile> findToPurge(Limit limit);
}
