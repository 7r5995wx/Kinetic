package com.kinetic.media.service;

import com.kinetic.foundation.error.InvalidMediaException;
import com.kinetic.foundation.error.PayloadTooLargeException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageProcessingServiceTest {

    // Canonical 1x1 VP8 WebP image
    private static final byte[] VALID_1X1_WEBP = Base64.getDecoder().decode(
            "UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoBAAEAAwA0JaQAA3AA/vuUAAA="
    );

    private final ImageProcessingService service = new ImageProcessingService();

    @Test
    void processesValidJpegAndResizesLargeImagesWithin512Pixels() throws IOException {
        byte[] jpeg = createBufferedImageBytes(1024, 512, "jpg", false);
        MockMultipartFile file = new MockMultipartFile("file", "photo.jpg", "image/jpeg", jpeg);

        ImageProcessingService.ProcessedImage processed = service.process(file);

        assertThat(processed.contentType()).isEqualTo("image/jpeg");
        assertThat(processed.width()).isEqualTo(512);
        assertThat(processed.height()).isEqualTo(256);
        assertThat(processed.content()).hasSizeLessThanOrEqualTo((int) ImageProcessingService.MAX_UPLOAD_BYTES);

        BufferedImage redecoded = ImageIO.read(new ByteArrayInputStream(processed.content()));
        assertThat(redecoded.getWidth()).isEqualTo(512);
        assertThat(redecoded.getHeight()).isEqualTo(256);
    }

    @Test
    void processesValidPngAndStripsInjectedTextMetadataChunks() throws IOException {
        byte[] basePng = createBufferedImageBytes(64, 64, "png", true);
        byte[] pngWithTextChunk = injectPngTextChunk(basePng, "Comment", "<script>alert(1)</script>");
        assertThat(new String(pngWithTextChunk, StandardCharsets.ISO_8859_1)).contains("<script>alert(1)</script>");

        MockMultipartFile file = new MockMultipartFile("file", "avatar.png", "image/png", pngWithTextChunk);
        ImageProcessingService.ProcessedImage processed = service.process(file);

        assertThat(processed.contentType()).isEqualTo("image/png");
        assertThat(processed.width()).isEqualTo(64);
        assertThat(processed.height()).isEqualTo(64);
        assertThat(new String(processed.content(), StandardCharsets.ISO_8859_1))
                .doesNotContain("<script>alert(1)</script>");
    }

    @Test
    void decodesValidWebpByMagicBytesEvenWithWrongMimeTypeAndNormalizesToPng() throws IOException {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "logo.bin",
                "application/octet-stream",
                VALID_1X1_WEBP
        );

        ImageProcessingService.ProcessedImage processed = service.process(file);

        assertThat(processed.contentType()).isEqualTo("image/png");
        assertThat(processed.width()).isEqualTo(1);
        assertThat(processed.height()).isEqualTo(1);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(processed.content()));
        assertThat(decoded).isNotNull();
        assertThat(decoded.getWidth()).isEqualTo(1);
    }

    @Test
    void rejectsSvgHtmlExeAndCorruptedPayloadsEvenIfSpoofedAsPng() {
        MockMultipartFile svg = new MockMultipartFile(
                "file",
                "evil.png",
                "image/png",
                "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"></svg>".getBytes(StandardCharsets.UTF_8)
        );
        MockMultipartFile html = new MockMultipartFile(
                "file",
                "fake.jpg",
                "image/jpeg",
                "<html><body>hi</body></html>".getBytes(StandardCharsets.UTF_8)
        );
        MockMultipartFile exe = new MockMultipartFile(
                "file",
                "malware.webp",
                "image/webp",
                new byte[]{'M', 'Z', 0x50, 0x00, 0x02, 0x00}
        );
        MockMultipartFile corruptJpeg = new MockMultipartFile(
                "file",
                "broken.jpg",
                "image/jpeg",
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10}
        );

        assertThatThrownBy(() -> service.process(svg)).isInstanceOf(InvalidMediaException.class);
        assertThatThrownBy(() -> service.process(html)).isInstanceOf(InvalidMediaException.class);
        assertThatThrownBy(() -> service.process(exe)).isInstanceOf(InvalidMediaException.class);
        assertThatThrownBy(() -> service.process(corruptJpeg)).isInstanceOf(InvalidMediaException.class);
    }

    @Test
    void rejectsOversizedFileGreaterThanTwoMegabytes() {
        byte[] tooLarge = new byte[(int) ImageProcessingService.MAX_UPLOAD_BYTES + 1024];
        tooLarge[0] = (byte) 0x89;
        tooLarge[1] = 0x50;
        tooLarge[2] = 0x4E;
        tooLarge[3] = 0x47;
        MockMultipartFile file = new MockMultipartFile("file", "huge.png", "image/png", tooLarge);

        assertThatThrownBy(() -> service.process(file)).isInstanceOf(PayloadTooLargeException.class);
    }

    @Test
    void rejectsImageBombWhoseHeaderExceedsPixelOrDimensionLimitsBeforePixelAllocation() throws IOException {
        byte[] fakeLargeHeaderPng = createPngWithIhdrOnly(5000, 5000);
        MockMultipartFile file = new MockMultipartFile("file", "bomb.png", "image/png", fakeLargeHeaderPng);

        assertThatThrownBy(() -> service.process(file))
                .isInstanceOf(InvalidMediaException.class)
                .hasMessageContaining("bounds");
    }

    private byte[] createBufferedImageBytes(int width, int height, String format, boolean alpha) throws IOException {
        BufferedImage img = new BufferedImage(
                width,
                height,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
        );
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(79, 70, 229));
        g.fillRect(0, 0, width, height);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return baos.toByteArray();
    }

    private byte[] injectPngTextChunk(byte[] png, String keyword, String text) throws IOException {
        byte[] keyBytes = keyword.getBytes(StandardCharsets.ISO_8859_1);
        byte[] textBytes = text.getBytes(StandardCharsets.ISO_8859_1);
        byte[] payload = new byte[keyBytes.length + 1 + textBytes.length];
        System.arraycopy(keyBytes, 0, payload, 0, keyBytes.length);
        payload[keyBytes.length] = 0;
        System.arraycopy(textBytes, 0, payload, keyBytes.length + 1, textBytes.length);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Keep PNG signature + IHDR chunk (first 33 bytes), then insert tEXt chunk, then rest
        out.write(png, 0, 33);
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(payload.length);
        byte[] type = "tEXt".getBytes(StandardCharsets.US_ASCII);
        dos.write(type);
        dos.write(payload);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(payload);
        dos.writeInt((int) crc.getValue());
        dos.flush();
        out.write(png, 33, png.length - 33);
        return out.toByteArray();
    }

    private byte[] createPngWithIhdrOnly(int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});

        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        DataOutputStream ihdrDos = new DataOutputStream(ihdr);
        ihdrDos.writeInt(width);
        ihdrDos.writeInt(height);
        ihdrDos.writeByte(8); // bit depth
        ihdrDos.writeByte(6); // RGBA
        ihdrDos.writeByte(0); // compression
        ihdrDos.writeByte(0); // filter
        ihdrDos.writeByte(0); // interlace
        ihdrDos.flush();
        byte[] ihdrBytes = ihdr.toByteArray();

        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(ihdrBytes.length);
        byte[] ihdrType = "IHDR".getBytes(StandardCharsets.US_ASCII);
        dos.write(ihdrType);
        dos.write(ihdrBytes);
        CRC32 crc = new CRC32();
        crc.update(ihdrType);
        crc.update(ihdrBytes);
        dos.writeInt((int) crc.getValue());
        // IEND
        dos.writeInt(0);
        byte[] iendType = "IEND".getBytes(StandardCharsets.US_ASCII);
        dos.write(iendType);
        CRC32 iendCrc = new CRC32();
        iendCrc.update(iendType);
        dos.writeInt((int) iendCrc.getValue());
        dos.flush();
        return out.toByteArray();
    }
}
