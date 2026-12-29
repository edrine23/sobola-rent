package com.sobolarent.files.application;

import com.sobolarent.platform.error.ErrorCode;

/** Error codes of the files module. Never renamed once released: apps branch on them. */
public enum FilesErrorCode implements ErrorCode {
    /** 400. The upload has no bytes. */
    FILE_EMPTY,
    /** 415. Not a type allowed for this purpose (judged from the bytes, not the name). */
    FILE_TYPE_NOT_ALLOWED,
    /** 413. Bigger than this purpose allows (photos 10 MB, documents 15 MB). */
    FILE_TOO_LARGE,
    /** 422. The virus scanner recognised malware. Nothing was stored. */
    FILE_INFECTED,
    /** 422. It claims to be an image but cannot be read, or has unreasonably many pixels. */
    IMAGE_UNREADABLE,
    /** 429. Too many uploads in the last hour; see Retry-After. */
    UPLOAD_LIMIT,
    /** 422. This person's files already use their storage allowance. */
    STORAGE_QUOTA_EXCEEDED,
    /** 404. No such file, or not one you may see (the same answer on purpose). */
    FILE_NOT_FOUND,
    /** 403. A private link that has run out. Ask for the file again to get fresh links. */
    FILE_LINK_EXPIRED,
    /** 409. Still waiting for its virus scan. Try again shortly. */
    FILE_NOT_READY,
    /** 409. Already used by a record; a file is attached once. */
    FILE_ALREADY_ATTACHED,
    /** 422. Uploaded for another purpose than the one it is being used for. */
    FILE_WRONG_PURPOSE,
    /** 409. A file in use is removed through the record that uses it. */
    FILE_IN_USE,
    /** 503. The file store cannot be reached. Try again. */
    STORAGE_UNAVAILABLE;

    @Override
    public String code() {
        return name();
    }
}
