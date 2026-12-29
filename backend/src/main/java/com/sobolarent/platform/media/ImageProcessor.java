package com.sobolarent.platform.media;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.stereotype.Component;

/**
 * Re-encodes every uploaded image (F6): applies the EXIF rotation, drops ALL metadata (GPS
 * location, camera serial, time), and writes plain JPEG at two sizes. Re-encoding also destroys
 * most tricks hidden in image files (polyglots, malformed chunks aimed at viewers).
 *
 * <p>Memory is the danger: a 48-megapixel phone photo is 190 MB once decoded. So the size is read
 * from the header first (a "decompression bomb" is refused before decoding), large images are
 * decoded subsampled (every 2nd/3rd... pixel, straight from the file), and at most two images are
 * processed at once.
 */
@Component
public class ImageProcessor {

    /** Refused outright: nothing legitimate is this big, and the header is cheap to read. */
    static final long MAX_PIXELS = 120_000_000L;

    static final float JPEG_QUALITY = 0.85f;

    private final Semaphore slots = new Semaphore(2);

    public record Processed(byte[] main, int width, int height, byte[] thumbnail) {}

    /** The upload is not an image we can read, or is unreasonably large. */
    public static class UnreadableImageException extends RuntimeException {

        public UnreadableImageException(String message) {
            super(message);
        }
    }

    /**
     * @param maxSide       longest side of the main version (no upscaling)
     * @param thumbnailSide longest side of the thumbnail; 0 = none
     */
    public Processed process(byte[] bytes, FileType type, int maxSide, int thumbnailSide) {
        if (!type.isImage()) {
            throw new IllegalArgumentException(type + " is not an image");
        }
        acquire();
        try {
            BufferedImage decoded = decode(bytes, maxSide);
            if (type == FileType.JPEG) {
                decoded = orient(decoded, ExifOrientation.read(bytes));
            }
            BufferedImage main = scale(decoded, maxSide);
            byte[] thumbnail = thumbnailSide > 0 ? jpeg(scale(main, thumbnailSide)) : null;
            return new Processed(jpeg(main), main.getWidth(), main.getHeight(), thumbnail);
        } finally {
            slots.release();
        }
    }

    private void acquire() {
        try {
            if (!slots.tryAcquire(30, TimeUnit.SECONDS)) {
                throw new UnreadableImageException("The server is busy processing images; try again");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UnreadableImageException("Interrupted");
        }
    }

    private static BufferedImage decode(byte[] bytes, int maxSide) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new UnreadableImageException("Not a readable image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true); // ignore metadata: we never keep it
                long width = reader.getWidth(0);
                long height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width * height > MAX_PIXELS) {
                    throw new UnreadableImageException("The image is too large (" + width + "x" + height + ")");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                // Decode at no more than twice the size we keep: enough for a sharp downscale.
                int step = (int) Math.max(1, Math.max(width, height) / (2L * maxSide));
                if (step > 1) {
                    param.setSourceSubsampling(step, step, 0, 0);
                }
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof UnreadableImageException unreadable) {
                throw unreadable;
            }
            throw new UnreadableImageException("Not a readable image");
        }
    }

    static BufferedImage orient(BufferedImage image, int orientation) {
        if (orientation == ExifOrientation.UPRIGHT) {
            return image;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        boolean swap = orientation >= 5;
        // Where pixel (x, y) of the stored image must go. AffineTransform(m00, m10, m01, m11, m02, m12):
        // x' = m00*x + m01*y + m02,  y' = m10*x + m11*y + m12.
        AffineTransform transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0); // mirrored left-right
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h); // upside down
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h); // mirrored top-bottom
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0); // mirrored along the diagonal
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0); // turn 90 degrees clockwise
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w); // mirrored along the other diagonal
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w); // turn 90 degrees counter-clockwise
            default -> null;
        };
        if (transform == null) {
            return image;
        }
        BufferedImage rotated = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rotated.createGraphics();
        try {
            g.drawImage(image, transform, null);
        } finally {
            g.dispose();
        }
        return rotated;
    }

    /** Fits within {@code maxSide}, never enlarges, always opaque RGB (transparency becomes white). */
    static BufferedImage scale(BufferedImage source, int maxSide) {
        double factor = Math.min(1.0, (double) maxSide / Math.max(source.getWidth(), source.getHeight()));
        BufferedImage current = source;
        int targetW = Math.max(1, (int) Math.round(source.getWidth() * factor));
        int targetH = Math.max(1, (int) Math.round(source.getHeight() * factor));
        // Halve repeatedly first: one big bilinear step from 4000 px to 400 px looks grainy.
        while (current.getWidth() / 2 >= targetW && current.getHeight() / 2 >= targetH) {
            current = draw(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return draw(current, targetW, targetH);
    }

    private static BufferedImage draw(BufferedImage source, int width, int height) {
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    /** A fresh JPEG with no metadata at all: nothing from the original file survives. */
    static byte[] jpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException ex) {
            throw new IllegalStateException("JPEG encoding failed", ex);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
