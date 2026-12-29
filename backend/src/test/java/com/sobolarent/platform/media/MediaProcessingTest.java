package com.sobolarent.platform.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** F5 and F6: types from the bytes; images rotated upright, stripped, resized, never bombed. */
class MediaProcessingTest {

    private final ImageProcessor processor = new ImageProcessor();

    @Test
    void typesAreRecognisedByTheirBytesOnly() {
        assertThat(FileType.detect(TestImages.jpeg(4, 4))).contains(FileType.JPEG);
        assertThat(FileType.detect(TestImages.png(4, 4))).contains(FileType.PNG);
        assertThat(FileType.detect("%PDF-1.7\n...".getBytes(StandardCharsets.US_ASCII)))
                .contains(FileType.PDF);
        assertThat(FileType.detect("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII)))
                .contains(FileType.WEBP);

        assertThat(FileType.detect(
                        "<svg xmlns=\"http://www.w3.org/2000/svg\"><script/></svg>".getBytes(StandardCharsets.UTF_8)))
                .isEmpty();
        assertThat(FileType.detect("<html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)))
                .isEmpty();
        assertThat(FileType.detect(new byte[] {'P', 'K', 3, 4, 0, 0})).isEmpty(); // zip, docx, xlsx
        assertThat(FileType.detect(new byte[] {'M', 'Z', 0, 0})).isEmpty(); // Windows executable
        assertThat(FileType.detect(new byte[] {(byte) 0xFF})).isEmpty();
    }

    @Test
    void aPhonePhotoComesOutUprightWithoutItsMetadata() {
        // Stored 800 wide x 400 high, EXIF: rotate 90 clockwise -> really a 400 x 800 portrait.
        byte[] upload = TestImages.phoneJpeg(800, 400, 6);
        assertThat(new String(upload, StandardCharsets.ISO_8859_1)).contains(TestImages.GPS_MARKER);

        ImageProcessor.Processed result = processor.process(upload, FileType.JPEG, 1600, 400);

        assertThat(result.width()).isEqualTo(400);
        assertThat(result.height()).isEqualTo(800);
        String output = new String(result.main(), StandardCharsets.ISO_8859_1);
        assertThat(output).doesNotContain(TestImages.GPS_MARKER).doesNotContain("Exif");
        // The red mark was top-left of the stored image; after a clockwise turn it is top-right.
        BufferedImage main = TestImages.read(result.main());
        assertThat(isRed(main.getRGB(main.getWidth() - 10, 10))).isTrue();
        assertThat(isRed(main.getRGB(10, main.getHeight() - 10))).isFalse();
    }

    @Test
    void imagesAreShrunkNeverEnlargedAndGetAThumbnail() {
        ImageProcessor.Processed big = processor.process(TestImages.png(3200, 1600), FileType.PNG, 1600, 400);
        assertThat(big.width()).isEqualTo(1600);
        assertThat(big.height()).isEqualTo(800);
        BufferedImage thumbnail = TestImages.read(big.thumbnail());
        assertThat(Math.max(thumbnail.getWidth(), thumbnail.getHeight())).isEqualTo(400);
        assertThat(FileType.detect(big.main())).contains(FileType.JPEG);

        ImageProcessor.Processed small = processor.process(TestImages.png(300, 200), FileType.PNG, 1600, 400);
        assertThat(small.width()).isEqualTo(300);
    }

    @Test
    void transparencyBecomesWhite() {
        ImageProcessor.Processed result = processor.process(TestImages.png(100, 100), FileType.PNG, 1600, 0);

        BufferedImage main = TestImages.read(result.main());
        int pixel = main.getRGB(90, 90) & 0xFFFFFF;
        assertThat(pixel).isGreaterThan(0xF0F0F0);
        assertThat(result.thumbnail()).isNull();
    }

    @Test
    void aDecompressionBombOrGarbageIsRefusedBeforeDecoding() {
        assertThatThrownBy(() -> processor.process(TestImages.pngBomb(), FileType.PNG, 1600, 400))
                .isInstanceOf(ImageProcessor.UnreadableImageException.class)
                .hasMessageContaining("too large");
        byte[] fake = new byte[200];
        fake[0] = (byte) 0xFF;
        fake[1] = (byte) 0xD8;
        fake[2] = (byte) 0xFF;
        assertThatThrownBy(() -> processor.process(fake, FileType.JPEG, 1600, 400))
                .isInstanceOf(ImageProcessor.UnreadableImageException.class);
    }

    @Test
    void everyExifOrientationEndsUpright() {
        for (int orientation = 1; orientation <= 8; orientation++) {
            ImageProcessor.Processed result =
                    processor.process(TestImages.phoneJpeg(800, 400, orientation), FileType.JPEG, 1600, 0);
            boolean turned = orientation >= 5;
            assertThat(result.width()).as("orientation " + orientation).isEqualTo(turned ? 400 : 800);
        }
    }

    private static boolean isRed(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        return r > 200 && g < 80;
    }
}
