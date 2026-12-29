package com.sobolarent.files;

import com.sobolarent.platform.media.FileType;
import com.sobolarent.platform.security.Permissions;
import java.util.Set;

/**
 * What a file is for. The purpose decides everything else: which types and sizes are allowed, how
 * images are resized, whether the bytes are sealed, and which staff permission opens it.
 */
public enum FilePurpose {

    /** A member's identity document (national ID, passport). Sealed; staff need file:read-sensitive. */
    KYC_DOCUMENT(Kind.DOCUMENT, true, Permissions.FILE_READ_SENSITIVE),
    /** A landlord's proof of ownership or authority. Sealed; staff need file:read-sensitive. */
    LANDLORD_DOCUMENT(Kind.DOCUMENT, true, Permissions.FILE_READ_SENSITIVE),
    /** Public once the listing is published. */
    LISTING_PHOTO(Kind.PHOTO, false, Permissions.USER_READ),
    MAINTENANCE_PHOTO(Kind.PHOTO, false, Permissions.USER_READ),
    PROFILE_PHOTO(Kind.PHOTO, false, Permissions.USER_READ);

    public enum Kind {
        /** JPEG, PNG or WebP up to 10 MB; kept at 1600 px with a 400 px thumbnail. */
        PHOTO(Set.of(FileType.JPEG, FileType.PNG, FileType.WEBP), 10L * 1024 * 1024, 1600, 400),
        /** PDF, JPEG or PNG up to 15 MB; images kept at 2400 px so ID details stay readable. */
        DOCUMENT(Set.of(FileType.PDF, FileType.JPEG, FileType.PNG), 15L * 1024 * 1024, 2400, 400);

        private final Set<FileType> allowed;
        private final long maxBytes;
        private final int maxSide;
        private final int thumbnailSide;

        Kind(Set<FileType> allowed, long maxBytes, int maxSide, int thumbnailSide) {
            this.allowed = allowed;
            this.maxBytes = maxBytes;
            this.maxSide = maxSide;
            this.thumbnailSide = thumbnailSide;
        }

        public Set<FileType> allowed() {
            return allowed;
        }

        public long maxBytes() {
            return maxBytes;
        }

        public int maxSide() {
            return maxSide;
        }

        public int thumbnailSide() {
            return thumbnailSide;
        }
    }

    private final Kind kind;
    private final boolean sensitive;
    private final String staffPermission;

    FilePurpose(Kind kind, boolean sensitive, String staffPermission) {
        this.kind = kind;
        this.sensitive = sensitive;
        this.staffPermission = staffPermission;
    }

    public Kind kind() {
        return kind;
    }

    /** Sealed by the application, and every staff view audited. */
    public boolean sensitive() {
        return sensitive;
    }

    /** The permission that lets staff open files of this purpose. */
    public String staffPermission() {
        return staffPermission;
    }
}
