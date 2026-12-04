package com.kinetic.media.service;

import com.kinetic.foundation.error.InvalidMediaException;
import com.kinetic.foundation.error.PayloadTooLargeException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

@Service
public class ImageProcessingService {

    public static final long MAX_UPLOAD_BYTES = 2L * 1024L * 1024L;
    public static final int MAX_INPUT_DIMENSION = 4096;
    public static final long MAX_INPUT_PIXELS = 12_000_000L;
    public static final int MAX_STORED_DIMENSION = 512;

    static {
        ImageIO.scanForPlugins();
    }

    public ProcessedImage process(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidMediaException("Please select an image file to upload");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new PayloadTooLargeException("Image must be 2 MB or smaller");
        }

        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (IOException ex) {
            throw new InvalidMediaException("Unable to read uploaded image");
        }

        if (rawBytes.length == 0) {
            throw new InvalidMediaException("Please select an image file to upload");
        }
        if (rawBytes.length > MAX_UPLOAD_BYTES) {
            throw new PayloadTooLargeException("Image must be 2 MB or smaller");
        }

        DetectedFormat detected = detectFormat(rawBytes);
        BufferedImage decoded = decodeSafely(rawBytes, detected.readerFormat());

        int targetWidth = decoded.getWidth();
        int targetHeight = decoded.getHeight();
        int largestDimension = Math.max(targetWidth, targetHeight);
        if (largestDimension > MAX_STORED_DIMENSION) {
            double scale = (double) MAX_STORED_DIMENSION / (double) largestDimension;
            targetWidth = Math.max(1, (int) Math.round(targetWidth * scale));
            targetHeight = Math.max(1, (int) Math.round(targetHeight * scale));
        }

        BufferedImage sanitized = redrawSanitized(decoded, targetWidth, targetHeight, detected.opaqueOutput());
        byte[] encoded = encodeCleanImage(sanitized, detected.writerFormat());
        if (encoded.length == 0 || encoded.length > MAX_UPLOAD_BYTES) {
            throw new PayloadTooLargeException("Processed image exceeds the 2 MB size limit");
        }

        return new ProcessedImage(detected.outputContentType(), targetWidth, targetHeight, encoded);
    }

    private DetectedFormat detectFormat(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return new DetectedFormat("JPEG", "JPEG", "image/jpeg", true);
        }

        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return new DetectedFormat("PNG", "PNG", "image/png", false);
        }

        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return new DetectedFormat("WEBP", "PNG", "image/png", false);
        }

        throw new InvalidMediaException("Unsupported image format. Only JPEG, PNG, and WebP images are allowed.");
    }

    private BufferedImage decodeSafely(byte[] bytes, String expectedReaderFormat) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(expectedReaderFormat);
        if (!readers.hasNext()) {
            throw new InvalidMediaException("Unsupported image format. Only JPEG, PNG, and WebP images are allowed.");
        }

        ImageReader reader = readers.next();
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width <= 0 || height <= 0
                    || width > MAX_INPUT_DIMENSION
                    || height > MAX_INPUT_DIMENSION
                    || (long) width * (long) height > MAX_INPUT_PIXELS) {
                throw new InvalidMediaException(
                        "Image dimensions exceed allowed bounds (max 4096x4096 and 12 megapixels)"
                );
            }

            BufferedImage decoded = reader.read(0);
            if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
                throw new InvalidMediaException("Uploaded file is not a valid image");
            }
            return decoded;
        } catch (InvalidMediaException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new InvalidMediaException("Uploaded file is corrupted or cannot be decoded as an image");
        } finally {
            reader.dispose();
        }
    }

    private BufferedImage redrawSanitized(BufferedImage source, int width, int height, boolean opaqueOutput) {
        int imageType = opaqueOutput ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        BufferedImage target = new BufferedImage(width, height, imageType);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (opaqueOutput) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, width, height);
            }
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private byte[] encodeCleanImage(BufferedImage image, String writerFormat) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(writerFormat);
        if (!writers.hasNext()) {
            throw new InvalidMediaException("Unable to process uploaded image");
        }

        ImageWriter writer = writers.next();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ImageOutputStream imageOutput = new MemoryCacheImageOutputStream(output)) {
            writer.setOutput(imageOutput);
            ImageWriteParam params = writer.getDefaultWriteParam();
            if ("JPEG".equalsIgnoreCase(writerFormat) && params.canWriteCompressed()) {
                params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                params.setCompressionQuality(0.88f);
            }
            writer.write(null, new IIOImage(image, null, null), params);
            imageOutput.flush();
            return output.toByteArray();
        } catch (IOException | RuntimeException ex) {
            throw new InvalidMediaException("Unable to re-encode uploaded image");
        } finally {
            writer.dispose();
        }
    }

    private record DetectedFormat(
            String readerFormat,
            String writerFormat,
            String outputContentType,
            boolean opaqueOutput
    ) {
    }

    public record ProcessedImage(
            String contentType,
            int width,
            int height,
            byte[] content
    ) {
    }
}
