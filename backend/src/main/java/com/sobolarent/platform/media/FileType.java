package com.sobolarent.platform.media;

import java.util.Optional;

/**
 * The file types we accept (F5), recognised by their first bytes ("magic numbers"), never by
 * the file name or the Content-Type the client claims: both are trivially faked, the bytes are
 * what a viewer will actually interpret.
 */
public enum FileType {
    JPEG("image/jpeg", true),
    PNG("image/png", true),
    WEBP("image/webp", true),
    PDF("application/pdf", false);

    private final String mimeType;
    private final boolean image;

    FileType(String mimeType, boolean image) {
        this.mimeType = mimeType;
        this.image = image;
    }

    public String mimeType() {
        return mimeType;
    }

    public boolean isImage() {
        return image;
    }

    /** @return empty for anything else (SVG, HTML, Office, archives, executables...) */
    public static Optional<FileType> detect(byte[] bytes) {
        if (startsWith(bytes, 0, 0xFF, 0xD8, 0xFF)) {
            return Optional.of(JPEG);
        }
        if (startsWith(bytes, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of(PNG);
        }
        if (startsWith(bytes, 0, 'R', 'I', 'F', 'F') && startsWith(bytes, 8, 'W', 'E', 'B', 'P')) {
            return Optional.of(WEBP);
        }
        if (startsWith(bytes, 0, '%', 'P', 'D', 'F', '-')) {
            return Optional.of(PDF);
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int offset, int... expected) {
        if (bytes.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((bytes[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
