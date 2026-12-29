package com.sobolarent.files;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * How other modules use uploaded files. The client uploads first and gets an id; the module then
 * attaches that id to its own record when the form is submitted. An upload never attached within
 * 24 hours is deleted.
 *
 * <p>Call these inside the caller's own transaction: they join it.
 */
public interface FilesApi {

    /**
     * Ties an upload to a record. Refused, and nothing changes, unless the file exists, was uploaded
     * by {@code ownerUserId}, has this purpose, is READY and is not attached yet: 404
     * {@code FILE_NOT_FOUND}, 422 {@code FILE_WRONG_PURPOSE}, 409 {@code FILE_NOT_READY} or
     * {@code FILE_ALREADY_ATTACHED}.
     *
     * @param recordType short upper-case name of the record, such as {@code USER_PHOTO}
     */
    void attach(UUID fileId, UUID ownerUserId, FilePurpose purpose, String recordType, UUID recordId);

    /** The record no longer uses the file (a photo replaced): it is deleted. Idempotent. */
    void release(UUID fileId);

    /** Listing photos go public when the listing is published, private again when it is not. */
    void setPublic(UUID fileId, boolean isPublic);

    /** Delete the file after this instant (the owning module's retention rule). */
    void retainUntil(UUID fileId, Instant until);

    /** Links for the signed-in user if they may see the file; empty otherwise, or if it is not ready. */
    Optional<FileLinks> linksForCurrentUser(UUID fileId);
}
