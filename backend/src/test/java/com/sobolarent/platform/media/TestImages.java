package com.sobolarent.platform.media;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

/** Images made on the fly for tests, including a phone-style JPEG with EXIF orientation and GPS. */
public final class TestImages {

    /** Text placed inside the fake EXIF block, standing in for GPS coordinates. */
    public static final String GPS_MARKER = "GPS-0.3476N-32.5825E";

    private TestImages() {}

    public static BufferedImage picture(int width, int height, boolean alpha) {
        BufferedImage image =
                new BufferedImage(width, height, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(alpha ? new Color(0, 0, 0, 0) : Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setColor(Color.RED);
        g.fillRect(0, 0, width / 2, height / 4); // a mark in the top-left, to check rotation
        g.dispose();
        return image;
    }

    public static byte[] png(int width, int height) {
        return encode(picture(width, height, true), "png");
    }

    public static byte[] jpeg(int width, int height) {
        return encode(picture(width, height, false), "jpeg");
    }

    /** A JPEG as a phone writes it: stored landscape, EXIF says "rotate 90 clockwise", plus a fake GPS tag. */
    public static byte[] phoneJpeg(int width, int height, int orientation) {
        byte[] plain = jpeg(width, height);
        byte[] marker = GPS_MARKER.getBytes(StandardCharsets.US_ASCII);
        // TIFF, big-endian: header (8) + IFD with one entry (2 + 12 + 4), then the marker text.
        ByteBuffer tiff = ByteBuffer.allocate(8 + 18 + marker.length);
        tiff.put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8);
        tiff.putShort((short) 1);
        tiff.putShort((short) 0x0112)
                .putShort((short) 3)
                .putInt(1)
                .putShort((short) orientation)
                .putShort((short) 0);
        tiff.putInt(0);
        tiff.put(marker);
        byte[] exif = ByteBuffer.allocate(6 + tiff.capacity())
                .put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
                .put(tiff.array())
                .array();
        ByteBuffer out = ByteBuffer.allocate(plain.length + 4 + exif.length);
        out.put(plain, 0, 2); // FF D8
        out.put((byte) 0xFF).put((byte) 0xE1).putShort((short) (exif.length + 2));
        out.put(exif);
        out.put(plain, 2, plain.length - 2);
        return out.array();
    }

    /** A PNG whose header claims 30000 x 30000 pixels (900 MP): a decompression bomb. */
    public static byte[] pngBomb() {
        byte[] small = png(10, 10);
        ByteBuffer copy = ByteBuffer.wrap(small.clone());
        copy.putInt(16, 30_000).putInt(20, 30_000); // IHDR width and height
        return copy.array();
    }

    public static BufferedImage read(byte[] bytes) {
        try {
            return ImageIO.read(new java.io.ByteArrayInputStream(bytes));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static byte[] encode(BufferedImage image, String format) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, format, out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
