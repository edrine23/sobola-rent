package com.sobolarent.platform.storage;

/** The object store could not be reached or refused the operation. Callers answer 503. */
public class StorageUnavailableException extends RuntimeException {

    public StorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
