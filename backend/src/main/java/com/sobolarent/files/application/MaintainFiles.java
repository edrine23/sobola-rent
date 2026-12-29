package com.sobolarent.files.application;

import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.files.domain.StoredFileRepository;
import com.sobolarent.platform.antivirus.MalwareScanner;
import com.sobolarent.platform.antivirus.ScannerUnavailableException;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.storage.ObjectStore;
import com.sobolarent.platform.storage.StorageUnavailableException;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps the store and the table in step:
 *
 * <ol>
 *   <li>uploads never attached within 24 hours, files past their {@code retain_until}, and rows stuck
 *       in STORING for an hour (a crash mid-upload) are deleted;
 *   <li>files waiting for a virus scan are scanned (infected ones deleted and audited);
 *   <li>deleted files lose their bytes ("purged"); the row stays as history.
 * </ol>
 *
 * Each step runs in its own short transactions, and never while talking to the scanner or store.
 */
@Slf4j
@Component
public class MaintainFiles {

    static final String AUDIT_INFECTED = "file.infected";
    static final Duration UNATTACHED_TTL = Duration.ofHours(24);
    static final Duration STUCK_STORING = Duration.ofHours(1);
    static final int BATCH = 200;

    private final StoredFileRepository files;
    private final ObjectStore store;
    private final MalwareScanner scanner;
    private final FileCrypto crypto;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    MaintainFiles(
            StoredFileRepository files,
            ObjectStore store,
            @Qualifier("malwareScanner") MalwareScanner scanner,
            FileCrypto crypto,
            AuditTrail auditTrail,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.files = files;
        this.store = store;
        this.scanner = scanner;
        this.crypto = crypto;
        this.auditTrail = auditTrail;
        this.clock = clock;
        this.transaction = transaction;
    }

    public void handle() {
        try {
            int deleted = deleteAbandoned();
            int scanned = rescanPending();
            int purged = purgeDeleted();
            if (deleted + scanned + purged > 0) {
                log.info("Files maintenance: {} deleted, {} scanned, {} purged", deleted, scanned, purged);
            }
        } catch (RuntimeException ex) {
            log.error("Files maintenance failed", ex);
        }
    }

    int deleteAbandoned() {
        Instant now = clock.now();
        Integer count = transaction.execute(
                status -> files.deleteAbandoned(now, now.minus(UNATTACHED_TTL), now.minus(STUCK_STORING)));
        return count == null ? 0 : count;
    }

    int rescanPending() {
        List<UUID> pending = transaction.execute(status -> files.findPendingScan(Limit.of(BATCH)));
        int done = 0;
        for (UUID id : pending == null ? List.<UUID>of() : pending) {
            StoredFile file = files.findById(id).orElse(null);
            if (file == null) {
                continue;
            }
            MalwareScanner.Verdict verdict;
            try {
                Optional<byte[]> stored = store.get(file.mainKey());
                if (stored.isEmpty()) {
                    // The bytes are gone, so the upload can never be used: delete it rather than
                    // retry it forever (or call nothing "clean").
                    transaction.executeWithoutResult(
                            status -> files.findById(id).ifPresent(current -> current.delete(clock.now())));
                    log.warn("Pending file {} has no stored bytes; deleted", id);
                    continue;
                }
                byte[] bytes = stored.get();
                verdict = scanner.scan(file.isSealed() ? crypto.open(bytes, id, StoredFile.MAIN) : bytes);
            } catch (ScannerUnavailableException | StorageUnavailableException ex) {
                transaction.executeWithoutResult(
                        status -> files.findById(id).ifPresent(current -> current.scanFailed(clock.now())));
                return done; // still down: no point trying the rest now
            }
            transaction.executeWithoutResult(status -> files.findById(id).ifPresent(current -> {
                if (verdict.infected()) {
                    current.delete(clock.now());
                    auditTrail.record(
                            Actor.system(),
                            AUDIT_INFECTED,
                            "FILE",
                            id.toString(),
                            Map.of(
                                    "signature", verdict.signature(),
                                    "owner", current.getOwnerUserId().toString()));
                } else {
                    current.scannedClean(clock.now());
                }
            }));
            done++;
        }
        return done;
    }

    int purgeDeleted() {
        List<StoredFile> toPurge = transaction.execute(status -> files.findToPurge(Limit.of(BATCH)));
        int purged = 0;
        for (StoredFile file : toPurge == null ? List.<StoredFile>of() : toPurge) {
            try {
                store.delete(file.mainKey());
                if (file.isHasThumbnail()) {
                    store.delete(file.thumbnailKey());
                }
            } catch (StorageUnavailableException ex) {
                log.warn("Could not purge file {}; will retry", file.getId(), ex);
                return purged;
            }
            transaction.executeWithoutResult(
                    status -> files.findById(file.getId()).ifPresent(current -> current.purged(clock.now())));
            purged++;
        }
        return purged;
    }
}
