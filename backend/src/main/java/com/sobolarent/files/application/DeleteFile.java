package com.sobolarent.files.application;

import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.files.domain.StoredFileRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The uploader removes an upload they no longer want (the wrong photo picked). A file in use is
 * removed through the record that uses it, never from under it.
 */
@Component
public class DeleteFile {

    private final StoredFileRepository files;
    private final CurrentUser currentUser;
    private final BusinessClock clock;

    DeleteFile(StoredFileRepository files, CurrentUser currentUser, BusinessClock clock) {
        this.files = files;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional
    public void handle(UUID fileId) {
        UUID me = currentUser.require().id();
        StoredFile file = files.findLive(fileId)
                .filter(candidate -> candidate.getOwnerUserId().equals(me))
                .orElseThrow(FileAccess::notFound);
        if (file.isAttached()) {
            throw new ApiException.Conflict(
                    FilesErrorCode.FILE_IN_USE, "This file is in use. Remove it where it is used.");
        }
        file.delete(clock.now());
    }
}
