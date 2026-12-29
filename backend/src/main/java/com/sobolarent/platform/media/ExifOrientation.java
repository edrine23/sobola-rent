package com.sobolarent.platform.media;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Reads the one EXIF value we keep: the orientation. Phones store photos as the sensor saw them
 * and add a tag saying "rotate me 90 degrees". Since we strip all metadata (F6), we must apply
 * that rotation first, or every portrait photo would end up lying on its side.
 *
 * <p>A deliberately small parser: JPEG APP1 segment -> "Exif\0\0" -> TIFF header -> first IFD ->
 * tag 0x0112. Anything malformed simply means "no rotation".
 */
final class ExifOrientation {

    /** 1 = upright; 3 = 180 degrees; 6 = 90 clockwise; 8 = 90 counter-clockwise; 2, 4, 5, 7 = mirrored. */
    static final int UPRIGHT = 1;

    private ExifOrientation() {}

    static int read(byte[] jpeg) {
        try {
            return find(ByteBuffer.wrap(jpeg));
        } catch (RuntimeException ex) {
            return UPRIGHT;
        }
    }

    private static int find(ByteBuffer jpeg) {
        int position = 2; // after FF D8
        while (position + 4 <= jpeg.limit()) {
            if ((jpeg.get(position) & 0xFF) != 0xFF) {
                return UPRIGHT;
            }
            int marker = jpeg.get(position + 1) & 0xFF;
            if (marker == 0xDA || marker == 0xD9) { // start of image data, or end: no EXIF before it
                return UPRIGHT;
            }
            int length = jpeg.getShort(position + 2) & 0xFFFF;
            if (marker == 0xE1 && length > 8 && isExifHeader(jpeg, position + 4)) {
                return fromTiff(jpeg.slice(position + 10, length - 8));
            }
            position += 2 + length;
        }
        return UPRIGHT;
    }

    private static boolean isExifHeader(ByteBuffer jpeg, int at) {
        return jpeg.get(at) == 'E'
                && jpeg.get(at + 1) == 'x'
                && jpeg.get(at + 2) == 'i'
                && jpeg.get(at + 3) == 'f'
                && jpeg.get(at + 4) == 0
                && jpeg.get(at + 5) == 0;
    }

    private static int fromTiff(ByteBuffer tiff) {
        tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int ifd = tiff.getInt(4);
        int entries = tiff.getShort(ifd) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = ifd + 2 + i * 12;
            if ((tiff.getShort(entry) & 0xFFFF) == 0x0112) {
                int value = tiff.getShort(entry + 8) & 0xFFFF;
                return value >= 1 && value <= 8 ? value : UPRIGHT;
            }
        }
        return UPRIGHT;
    }
}
