package com.sobolarent.files.application;

import com.sobolarent.files.FileAccessPolicy;
import com.sobolarent.files.FileLinks;
import com.sobolarent.files.FilePurpose;
import com.sobolarent.files.config.FilesProperties;
import com.sobolarent.files.domain.StoredFile;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who may see a file, and the links they get. In order:
 *
 * <ol>
 *   <li>the uploader, always;
 *   <li>anyone, for a public file (published listing photos);
 *   <li>the owning module's {@link FileAccessPolicy} for that purpose, if it registered one;
 *   <li>staff holding the purpose's permission; for sensitive purposes every such view is audited as
 *       {@code file.viewed}.
 * </ol>
 *
 * Everything else is denied, and denial looks like "not found".
 */
@Component
class FileAccess {

    static final String AUDIT_VIEWED = "file.viewed";

    private final Map<FilePurpose, FileAccessPolicy> policies = new EnumMap<>(FilePurpose.class);
    private final CurrentUser currentUser;
    private final FileCrypto crypto;
    private final FilesProperties properties;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    FileAccess(
            List<FileAccessPolicy> policies,
            CurrentUser currentUser,
            FileCrypto crypto,
            FilesProperties properties,
            AuditTrail auditTrail,
            BusinessClock clock) {
        for (FileAccessPolicy policy : policies) {
            if (this.policies.put(policy.purpose(), policy) != null) {
                throw new IllegalStateException("Two FileAccessPolicy beans for " + policy.purpose());
            }
        }
        this.currentUser = currentUser;
        this.crypto = crypto;
        this.properties = properties;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    static ApiException.NotFound notFound() {
        return new ApiException.NotFound(FilesErrorCode.FILE_NOT_FOUND, "No such file.");
    }

    boolean canRead(StoredFile file, AuthenticatedUser viewer) {
        if (file.getOwnerUserId().equals(viewer.id()) || file.isPublicFile()) {
            return true;
        }
        FileAccessPolicy policy = policies.get(file.getPurpose());
        if (policy != null
                && policy.canRead(
                        viewer.id(),
                        new FileAccessPolicy.FileRef(
                                file.getId(), file.getOwnerUserId(), file.getAttachedType(), file.getAttachedId()))) {
            return true;
        }
        return viewer.hasPermission(file.getPurpose().staffPermission());
    }

    /**
     * Links for {@code viewer}, after {@link #canRead}. Runs inside the caller's transaction: a staff
     * view of a sensitive file is audited in it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    FileLinks linksFor(StoredFile file, AuthenticatedUser viewer) {
        if (file.getPurpose().sensitive() && !file.getOwnerUserId().equals(viewer.id())) {
            auditTrail.record(
                    currentUser.actor(),
                    AUDIT_VIEWED,
                    "FILE",
                    file.getId().toString(),
                    Map.of(
                            "purpose", file.getPurpose().name(),
                            "owner", file.getOwnerUserId().toString()));
        }
        return links(file);
    }

    /** Public files get permanent links; private ones links that expire. */
    FileLinks links(StoredFile file) {
        String base = "/api/v1/files/" + file.getId() + "/content?v=";
        if (file.isPublicFile()) {
            return new FileLinks(
                    base + StoredFile.MAIN, file.isHasThumbnail() ? base + StoredFile.THUMBNAIL : null, null);
        }
        long exp = clock.now().plus(properties.linkTtl()).getEpochSecond();
        String main =
                base + StoredFile.MAIN + "&exp=" + exp + "&sig=" + crypto.sign(file.getId(), StoredFile.MAIN, exp);
        String thumbnail = file.isHasThumbnail()
                ? base + StoredFile.THUMBNAIL + "&exp=" + exp + "&sig="
                        + crypto.sign(file.getId(), StoredFile.THUMBNAIL, exp)
                : null;
        return new FileLinks(main, thumbnail, Instant.ofEpochSecond(exp));
    }
}
