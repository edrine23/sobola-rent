package com.sobolarent.files.application;

import com.sobolarent.files.FilePurpose;
import com.sobolarent.files.config.FilesSettings;
import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.files.domain.StoredFileRepository;
import com.sobolarent.platform.antivirus.MalwareScanner;
import com.sobolarent.platform.antivirus.ScannerUnavailableException;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.media.FileType;
import com.sobolarent.platform.media.ImageProcessor;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.storage.ObjectStore;
import com.sobolarent.platform.storage.StorageUnavailableException;
import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One multipart request in, a checked and stored file out. The steps, cheapest first:
 *
 * <ol>
 *   <li>the hourly upload limit;
 *   <li>a virus scan of the bytes as uploaded (scanner down: stored, unusable until scanned);
 *   <li>the type, judged from the bytes, and the size, against the purpose;
 *   <li>images re-encoded: rotated upright, metadata gone, two sizes;
 *   <li>the storage quota under a per-person lock, then a STORING row, the bytes (sealed for
 *       sensitive purposes), and the row marked ready.
 * </ol>
 *
 * Row first, bytes second: a crash in between leaves a STORING row the maintenance job finds,
 * never bytes nobody knows about. No transaction around the whole: scanning and storing must not
 * hold a database connection.
 */
@Slf4j
@Component
public class UploadFile {

    static final String AUDIT_INFECTED = "file.upload_infected";

    private final StoredFileRepository files;
    private final MalwareScanner scanner;
    private final ImageProcessor images;
    private final ObjectStore store;
    private final FileCrypto crypto;
    private final FileAccess access;
    private final Settings settings;
    private final AdvisoryLocks locks;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    UploadFile(
            StoredFileRepository files,
            @Qualifier("malwareScanner") MalwareScanner scanner,
            ImageProcessor images,
            ObjectStore store,
            FileCrypto crypto,
            FileAccess access,
            Settings settings,
            AdvisoryLocks locks,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.files = files;
        this.scanner = scanner;
        this.images = images;
        this.store = store;
        this.crypto = crypto;
        this.access = access;
        this.settings = settings;
        this.locks = locks;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    public FileView handle(byte[] bytes, String originalName, FilePurpose purpose) {
        AuthenticatedUser me = currentUser.require();
        if (bytes == null || bytes.length == 0) {
            throw new ApiException.BadRequest(FilesErrorCode.FILE_EMPTY, "The file is empty.");
        }
        int perHour = settings.get(FilesSettings.UPLOADS_PER_USER_PER_HOUR);
        if (files.countUploadedSince(me.id(), clock.now().minus(Duration.ofHours(1))) >= perHour) {
            throw new ApiException.RateLimited(
                    FilesErrorCode.UPLOAD_LIMIT,
                    "You have uploaded many files in the last hour. Try again later.",
                    Duration.ofMinutes(10));
        }

        boolean scanned = scan(bytes, me, purpose);
        FilePurpose.Kind kind = purpose.kind();
        FileType type = FileType.detect(bytes)
                .filter(kind.allowed()::contains)
                .orElseThrow(() -> new ApiException.UnsupportedMediaType(
                        FilesErrorCode.FILE_TYPE_NOT_ALLOWED,
                        "This kind of file is not accepted here. Allowed: "
                                + kind.allowed().stream()
                                        .map(FileType::name)
                                        .sorted()
                                        .toList() + "."));
        if (bytes.length > kind.maxBytes()) {
            throw new ApiException.PayloadTooLarge(
                    FilesErrorCode.FILE_TOO_LARGE,
                    "The file is larger than " + kind.maxBytes() / (1024 * 1024) + " MB.");
        }

        byte[] main = bytes;
        byte[] thumbnail = null;
        Integer width = null;
        Integer height = null;
        String contentType = type.mimeType();
        if (type.isImage()) {
            ImageProcessor.Processed processed;
            try {
                processed = images.process(bytes, type, kind.maxSide(), kind.thumbnailSide());
            } catch (ImageProcessor.UnreadableImageException ex) {
                throw new ApiException.BusinessRuleViolation(
                        FilesErrorCode.IMAGE_UNREADABLE, "The image could not be read: " + ex.getMessage() + ".");
            }
            main = processed.main();
            thumbnail = processed.thumbnail();
            width = processed.width();
            height = processed.height();
            contentType = FileType.JPEG.mimeType();
        }

        Instant now = clock.now();
        UUID id = UuidV7.generate(now);
        long storedBytes = (long) main.length + (thumbnail == null ? 0L : thumbnail.length);
        StoredFile.Content content = new StoredFile.Content(
                contentType, storedBytes, sha256(bytes), width, height, thumbnail != null, purpose.sensitive());
        String key = storageKey(purpose, id, now);
        StoredFile file = transaction.execute(status -> {
            locks.lock("files.quota:" + me.id());
            long capBytes = settings.get(FilesSettings.STORAGE_MB_PER_USER) * 1024L * 1024L;
            if (files.storedBytesOf(me.id()) + storedBytes > capBytes) {
                throw new ApiException.BusinessRuleViolation(
                        FilesErrorCode.STORAGE_QUOTA_EXCEEDED,
                        "Your files use all of your storage. Remove some first.");
            }
            return files.saveAndFlush(new StoredFile(
                    id, me.id(), purpose, displayName(originalName), content, store.kind(), key, clock.now()));
        });

        try {
            store.put(file.mainKey(), purpose.sensitive() ? crypto.seal(main, id, StoredFile.MAIN) : main, contentType);
            if (thumbnail != null) {
                store.put(
                        file.thumbnailKey(),
                        purpose.sensitive() ? crypto.seal(thumbnail, id, StoredFile.THUMBNAIL) : thumbnail,
                        FileType.JPEG.mimeType());
            }
        } catch (StorageUnavailableException ex) {
            log.error("File store failed for upload {}", id, ex);
            transaction.executeWithoutResult(
                    status -> files.findById(id).ifPresent(stored -> stored.delete(clock.now())));
            throw new ApiException.ServiceUnavailable(
                    FilesErrorCode.STORAGE_UNAVAILABLE, "Files cannot be stored right now. Try again in a moment.");
        }

        return transaction.execute(status -> {
            StoredFile stored = files.findById(id).orElseThrow();
            stored.stored(scanned, clock.now());
            files.flush();
            return FileView.of(stored, stored.isReady() ? access.links(stored) : null);
        });
    }

    /** @return true when scanned clean; false when no verdict could be had */
    private boolean scan(byte[] bytes, AuthenticatedUser me, FilePurpose purpose) {
        MalwareScanner.Verdict verdict;
        try {
            verdict = scanner.scan(bytes);
        } catch (ScannerUnavailableException ex) {
            log.warn("Virus scanner unavailable; the upload waits for a later scan: {}", ex.getMessage());
            return false;
        }
        if (verdict.infected()) {
            transaction.executeWithoutResult(status -> auditTrail.record(
                    currentUser.actor(),
                    AUDIT_INFECTED,
                    "USER",
                    me.id().toString(),
                    Map.of("signature", verdict.signature(), "purpose", purpose.name())));
            throw new ApiException.BusinessRuleViolation(
                    FilesErrorCode.FILE_INFECTED, "The file was refused: the virus scanner flagged it.");
        }
        return true;
    }

    /** Random, and nothing about the person: {@code profile-photo/2026/12/<uuid>}. */
    private static String storageKey(FilePurpose purpose, UUID id, Instant now) {
        var date = now.atOffset(ZoneOffset.UTC);
        return purpose.name().toLowerCase().replace('_', '-') + "/" + date.getYear() + "/"
                + String.format("%02d", date.getMonthValue()) + "/" + id;
    }

    /** Only for showing back to people: path parts, quotes and control characters removed. */
    static String displayName(String name) {
        if (name == null) {
            return null;
        }
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1)
                .replaceAll("[\\p{Cntrl}\"]", "")
                .trim();
        if (base.isEmpty()) {
            return null;
        }
        return base.length() > 255 ? base.substring(0, 255) : base;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
