package com.sobolarent.files.application;

import com.sobolarent.files.FileLinks;
import com.sobolarent.files.FilePurpose;
import com.sobolarent.files.FilesApi;
import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.files.domain.StoredFileRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The {@link FilesApi} other modules call. Every method joins the caller's transaction. */
@Component
class FilesApiImpl implements FilesApi {

    private static final Pattern RECORD_TYPE = Pattern.compile("[A-Z][A-Z0-9_]{1,39}");

    private final StoredFileRepository files;
    private final FileAccess access;
    private final CurrentUser currentUser;
    private final BusinessClock clock;

    FilesApiImpl(StoredFileRepository files, FileAccess access, CurrentUser currentUser, BusinessClock clock) {
        this.files = files;
        this.access = access;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void attach(UUID fileId, UUID ownerUserId, FilePurpose purpose, String recordType, UUID recordId) {
        if (recordType == null || !RECORD_TYPE.matcher(recordType).matches()) {
            throw new IllegalArgumentException("recordType must look like USER_PHOTO: " + recordType);
        }
        // Someone else's upload is "not found": an id is no proof of anything.
        StoredFile file = files.findLive(fileId)
                .filter(candidate -> candidate.getOwnerUserId().equals(ownerUserId))
                .orElseThrow(FileAccess::notFound);
        if (file.getPurpose() != purpose) {
            throw new ApiException.BusinessRuleViolation(
                    FilesErrorCode.FILE_WRONG_PURPOSE,
                    "This file was uploaded as " + file.getPurpose() + ", not " + purpose + ".");
        }
        if (!file.isReady()) {
            throw new ApiException.Conflict(
                    FilesErrorCode.FILE_NOT_READY, "This file is still being checked. Try again shortly.");
        }
        if (file.isAttached()) {
            throw new ApiException.Conflict(FilesErrorCode.FILE_ALREADY_ATTACHED, "This file is already in use.");
        }
        file.attach(recordType, recordId, clock.now());
    }

    @Override
    @Transactional
    public void release(UUID fileId) {
        files.findLive(fileId).ifPresent(file -> file.delete(clock.now()));
    }

    @Override
    @Transactional
    public void setPublic(UUID fileId, boolean isPublic) {
        StoredFile file = files.findLive(fileId).orElseThrow(FileAccess::notFound);
        if (isPublic && (!file.isReady() || !file.isAttached())) {
            throw new ApiException.Conflict(
                    FilesErrorCode.FILE_NOT_READY, "Only a checked file that is in use can be made public.");
        }
        file.makePublic(isPublic, clock.now());
    }

    @Override
    @Transactional
    public void retainUntil(UUID fileId, Instant until) {
        files.findLive(fileId).orElseThrow(FileAccess::notFound).retainUntil(until, clock.now());
    }

    @Override
    @Transactional
    public Optional<FileLinks> linksForCurrentUser(UUID fileId) {
        Optional<AuthenticatedUser> viewer = currentUser.find();
        if (viewer.isEmpty() || fileId == null) {
            return Optional.empty();
        }
        return files.findLive(fileId)
                .filter(StoredFile::isReady)
                .filter(file -> access.canRead(file, viewer.get()))
                .map(file -> access.linksFor(file, viewer.get()));
    }
}
