package com.sobolarent.files.application;

import com.sobolarent.files.FileLinks;
import com.sobolarent.files.domain.StoredFile;
import java.time.Instant;
import java.util.UUID;

/**
 * A file as its viewer sees it.
 *
 * @param status READY, or PENDING_SCAN (not viewable yet: ask again shortly)
 * @param links null until READY
 * @param attached whether a record uses it (an unattached upload is deleted after 24 hours)
 */
public record FileView(
        UUID id,
        String purpose,
        String status,
        String contentType,
        long sizeBytes,
        Integer width,
        Integer height,
        String originalName,
        boolean attached,
        Instant createdAt,
        FileLinks links) {

    static FileView of(StoredFile file, FileLinks links) {
        return new FileView(
                file.getId(),
                file.getPurpose().name(),
                file.getStatus().name(),
                file.getContentType(),
                file.getStoredBytes(),
                file.getWidth(),
                file.getHeight(),
                file.getOriginalName(),
                file.isAttached(),
                file.getCreatedAt(),
                links);
    }
}
