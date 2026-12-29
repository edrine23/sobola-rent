package com.sobolarent.files.domain;

import com.sobolarent.files.FilePurpose;
import com.sobolarent.platform.storage.ObjectStore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One uploaded file: what it is, who uploaded it, what uses it, and where its bytes are. The bytes
 * live in the object store under {@link #mainKey()} and {@link #thumbnailKey()}. Deleted rows stay
 * as history; the maintenance job purges their bytes.
 */
@Getter
@Entity
@Table(name = "stored_file")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StoredFile {

    public static final String MAIN = "main";
    public static final String THUMBNAIL = "thumb";

    public enum Status {
        /** The row exists, the bytes are being written. Cleaned up if it stays like this (a crash). */
        STORING,
        /** Stored, but no virus-scan verdict yet (the scanner was down): unusable until scanned. */
        PENDING_SCAN,
        READY
    }

    /** Everything about the bytes, decided before the row is written. */
    public record Content(
            String contentType,
            long storedBytes,
            String sha256,
            Integer width,
            Integer height,
            boolean hasThumbnail,
            boolean sealed) {}

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, updatable = false)
    private FilePurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    @Column(name = "content_type", nullable = false, updatable = false)
    private String contentType;

    @Column(name = "stored_bytes", nullable = false, updatable = false)
    private long storedBytes;

    @Column(name = "original_name", updatable = false)
    private String originalName;

    @Column(name = "sha256", nullable = false, updatable = false, columnDefinition = "bpchar(64)")
    private String sha256;

    @Column(name = "width", updatable = false)
    private Integer width;

    @Column(name = "height", updatable = false)
    private Integer height;

    @Column(name = "has_thumbnail", nullable = false, updatable = false)
    private boolean hasThumbnail;

    @Enumerated(EnumType.STRING)
    @Column(name = "store", nullable = false, updatable = false)
    private ObjectStore.Kind store;

    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Column(name = "sealed", nullable = false, updatable = false)
    private boolean sealed;

    @Column(name = "is_public", nullable = false)
    private boolean publicFile;

    @Column(name = "attached_type")
    private String attachedType;

    @Column(name = "attached_id")
    private UUID attachedId;

    @Column(name = "attached_at")
    private Instant attachedAt;

    @Column(name = "retain_until")
    private Instant retainUntil;

    @Column(name = "scan_attempts", nullable = false)
    private int scanAttempts;

    @Column(name = "scanned_at")
    private Instant scannedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "purged_at")
    private Instant purgedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public StoredFile(
            UUID id,
            UUID ownerUserId,
            FilePurpose purpose,
            String originalName,
            Content content,
            ObjectStore.Kind store,
            String storageKey,
            Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.ownerUserId = Objects.requireNonNull(ownerUserId, "ownerUserId");
        this.purpose = Objects.requireNonNull(purpose, "purpose");
        this.originalName = originalName;
        this.contentType = content.contentType();
        this.storedBytes = content.storedBytes();
        this.sha256 = content.sha256();
        this.width = content.width();
        this.height = content.height();
        this.hasThumbnail = content.hasThumbnail();
        this.sealed = content.sealed();
        this.store = Objects.requireNonNull(store, "store");
        this.storageKey = ObjectStore.requireValidKey(storageKey);
        this.status = Status.STORING;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public String mainKey() {
        return storageKey + "/" + MAIN;
    }

    public String thumbnailKey() {
        return storageKey + "/" + THUMBNAIL;
    }

    /** The bytes are in the store: usable now, or once a scan clears them. */
    public void stored(boolean scanned, Instant now) {
        if (status == Status.STORING) {
            status = scanned ? Status.READY : Status.PENDING_SCAN;
            scannedAt = scanned ? now : null;
            updatedAt = now;
        }
    }

    public void scanFailed(Instant now) {
        scanAttempts++;
        updatedAt = now;
    }

    public void scannedClean(Instant now) {
        if (status == Status.PENDING_SCAN) {
            status = Status.READY;
            scannedAt = now;
            scanAttempts++;
            updatedAt = now;
        }
    }

    public boolean isReady() {
        return status == Status.READY && !isDeleted();
    }

    public boolean isAttached() {
        return attachedAt != null;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void attach(String recordType, UUID recordId, Instant now) {
        this.attachedType = Objects.requireNonNull(recordType, "recordType");
        this.attachedId = Objects.requireNonNull(recordId, "recordId");
        this.attachedAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public void makePublic(boolean isPublic, Instant now) {
        this.publicFile = isPublic;
        this.updatedAt = now;
    }

    public void retainUntil(Instant until, Instant now) {
        this.retainUntil = until;
        this.updatedAt = now;
    }

    /** Soft delete: the maintenance job removes the bytes. Idempotent. */
    public void delete(Instant now) {
        if (deletedAt == null) {
            publicFile = false;
            deletedAt = now;
            updatedAt = now;
        }
    }

    public void purged(Instant now) {
        purgedAt = now;
        updatedAt = now;
    }
}
