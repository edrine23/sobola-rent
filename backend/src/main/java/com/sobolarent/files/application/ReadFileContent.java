package com.sobolarent.files.application;

import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.files.domain.StoredFileRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.storage.ObjectStore;
import com.sobolarent.platform.storage.StorageUnavailableException;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The bytes behind a link. No sign-in: the link itself is the permission. Either it carries a
 * valid, unexpired signature for exactly this file and variant, or the file is public. Anything else
 * answers "not found", except a genuine but expired link (403 {@code FILE_LINK_EXPIRED}, so the
 * client knows to fetch fresh links).
 */
@Slf4j
@Component
public class ReadFileContent {

    private final StoredFileRepository files;
    private final ObjectStore store;
    private final FileCrypto crypto;
    private final BusinessClock clock;

    ReadFileContent(StoredFileRepository files, ObjectStore store, FileCrypto crypto, BusinessClock clock) {
        this.files = files;
        this.store = store;
        this.crypto = crypto;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public FileContent handle(UUID fileId, String variant, Long expiresAt, String signature) {
        if (!StoredFile.MAIN.equals(variant) && !StoredFile.THUMBNAIL.equals(variant)) {
            throw FileAccess.notFound();
        }
        StoredFile file = files.findLive(fileId).filter(StoredFile::isReady).orElseThrow(FileAccess::notFound);
        if (StoredFile.THUMBNAIL.equals(variant) && !file.isHasThumbnail()) {
            throw FileAccess.notFound();
        }
        boolean signed = signature != null && expiresAt != null;
        if (signed) {
            if (!crypto.verify(signature, fileId, variant, expiresAt)) {
                throw FileAccess.notFound();
            }
            if (clock.now().getEpochSecond() > expiresAt) {
                throw new ApiException.Forbidden(
                        FilesErrorCode.FILE_LINK_EXPIRED, "This link has expired. Ask for the file again.");
            }
        } else if (!file.isPublicFile()) {
            throw FileAccess.notFound();
        }

        String key = StoredFile.THUMBNAIL.equals(variant) ? file.thumbnailKey() : file.mainKey();
        Optional<byte[]> stored;
        try {
            stored = store.get(key);
        } catch (StorageUnavailableException ex) {
            throw new ApiException.ServiceUnavailable(
                    FilesErrorCode.STORAGE_UNAVAILABLE, "The file cannot be read right now.");
        }
        byte[] bytes = stored.orElseThrow(() -> {
            log.error("File {} is READY but its bytes are missing from the store ({})", fileId, key);
            return FileAccess.notFound();
        });
        if (file.isSealed()) {
            bytes = crypto.open(bytes, fileId, variant);
        }
        String contentType = StoredFile.THUMBNAIL.equals(variant) ? "image/jpeg" : file.getContentType();
        return new FileContent(bytes, contentType, file.getOriginalName(), file.isPublicFile() && !signed);
    }
}
