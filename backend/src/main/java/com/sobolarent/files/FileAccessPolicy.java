package com.sobolarent.files;

import java.util.UUID;

/**
 * A module's rule for who besides the uploader may open its files, for example the tenancy module
 * letting a landlord see a tenant's maintenance photos. Register one bean per purpose. Without a
 * policy only the uploader, and staff with the purpose's permission, may see a file: deny by
 * default.
 */
public interface FileAccessPolicy {

    FilePurpose purpose();

    /** @param viewerId the signed-in user asking */
    boolean canRead(UUID viewerId, FileRef file);

    /** What the policy may know about a file. */
    record FileRef(UUID id, UUID ownerUserId, String recordType, UUID recordId) {}
}
