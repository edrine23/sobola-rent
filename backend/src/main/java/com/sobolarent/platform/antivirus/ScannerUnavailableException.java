package com.sobolarent.platform.antivirus;

/** No verdict: the scanner is down, timed out or answered something unexpected. Scan again later. */
public class ScannerUnavailableException extends RuntimeException {

    public ScannerUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
