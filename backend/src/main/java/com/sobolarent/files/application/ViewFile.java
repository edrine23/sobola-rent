package com.sobolarent.files.application;

import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.files.domain.StoredFileRepository;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.CurrentUser;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** A file's details and fresh links, for whoever may see it. Not allowed looks like not found. */
@Component
public class ViewFile {

    private final StoredFileRepository files;
    private final FileAccess access;
    private final CurrentUser currentUser;

    ViewFile(StoredFileRepository files, FileAccess access, CurrentUser currentUser) {
        this.files = files;
        this.access = access;
        this.currentUser = currentUser;
    }

    /** Not read-only: a staff view of a sensitive file writes an audit entry. */
    @Transactional
    public FileView handle(UUID fileId) {
        AuthenticatedUser me = currentUser.require();
        StoredFile file = files.findLive(fileId)
                .filter(candidate -> candidate.getStatus() != StoredFile.Status.STORING)
                .filter(candidate -> access.canRead(candidate, me))
                .orElseThrow(FileAccess::notFound);
        return FileView.of(file, file.isReady() ? access.linksFor(file, me) : null);
    }
}
