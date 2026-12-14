
package nic.meg.mcap.utils;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import javax.imageio.ImageIO;

import org.springframework.web.multipart.MultipartFile;

public final class FileUploadValidator {

    public static final long KB = 1024L;

    private static final long PHOTO_MAX = 200 * KB;
    private static final long SIGNATURE_MAX = 30 * KB;
    private static final long OTHER_MAX = 500 * KB;

    private static final Set<String> IMAGE_EXTENSIONS =
            Set.of("jpg", "jpeg", "png");

    private static final Set<String> DOCUMENT_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "pdf");

    private static final byte[] JPEG_SIGNATURE = {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF
    };

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47,
            0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final byte[] PDF_SIGNATURE = {
            0x25, 0x50, 0x44, 0x46, 0x2D
    };

    private static final String[] FORBIDDEN_PDF_MARKERS = {
            "/JavaScript",
            "/JS",
            "/Launch",
            "/EmbeddedFile",
            "/OpenAction",
            "/RichMedia"
    };

    private FileUploadValidator() {
    }

    public static ValidatedFile validate(
            MultipartFile file,
            String documentType) throws IOException {

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a file.");
        }

        if (documentType == null || documentType.isBlank()) {
            throw new IllegalArgumentException("Document type is required.");
        }

        String extension = validateFilename(file.getOriginalFilename());

        validateDocumentTypeAndExtension(documentType, extension);

        byte[] content = file.getBytes();

        validateSize(content.length, documentType);

        String detectedMimeType = detectMimeType(content);

        validateExtensionMatchesContent(extension, detectedMimeType);

        if (detectedMimeType.startsWith("image/")) {
            validateImage(content);
        } else if ("application/pdf".equals(detectedMimeType)) {
            validatePdf(content);
        } else {
            throw new IllegalArgumentException("Unsupported file content.");
        }

        return new ValidatedFile(
                extension,
                detectedMimeType,
                content
        );
    }

    private static String validateFilename(String originalFilename) {

        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("File name is missing.");
        }

        if (originalFilename.length() > 120) {
            throw new IllegalArgumentException(
                    "File name must not exceed 120 characters.");
        }

        if (originalFilename.contains("/") ||
                originalFilename.contains("\\") ||
                originalFilename.contains("..")) {
            throw new IllegalArgumentException("Invalid file name.");
        }

        for (int i = 0; i < originalFilename.length(); i++) {
            char c = originalFilename.charAt(i);

            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("Invalid file name.");
            }
        }

        int dot = originalFilename.lastIndexOf('.');

        if (dot <= 0 || dot == originalFilename.length() - 1) {
            throw new IllegalArgumentException(
                    "File must have a valid extension.");
        }

        String extension =
                originalFilename.substring(dot + 1).toLowerCase(Locale.ROOT);

        if (!extension.matches("[a-z0-9]{2,5}")) {
            throw new IllegalArgumentException("Invalid file extension.");
        }

        return extension;
    }

    private static void validateDocumentTypeAndExtension(
            String documentType,
            String extension) {

        if ("Photo".equalsIgnoreCase(documentType)) {
            if (!IMAGE_EXTENSIONS.contains(extension)) {
                throw new IllegalArgumentException(
                        "Applicant photo must be JPG, JPEG or PNG.");
            }
            return;
        }

        if ("Signature".equalsIgnoreCase(documentType)) {
            if (!Set.of("jpg", "jpeg").contains(extension)) {
                throw new IllegalArgumentException(
                        "Signature must be JPG or JPEG.");
            }
            return;
        }

        if (!DOCUMENT_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException(
                    "Only PDF, JPG, JPEG and PNG files are accepted.");
        }
    }

    private static void validateSize(long size, String documentType) {

        long min;
        long max;

        if ("Photo".equalsIgnoreCase(documentType)) {
            min = 10 * KB;
            max = PHOTO_MAX;
        } else if ("Signature".equalsIgnoreCase(documentType)) {
            min = 4 * KB;
            max = SIGNATURE_MAX;
        } else {
            min = 10 * KB;
            max = OTHER_MAX;
        }

        if (size < min) {
            throw new IllegalArgumentException(
                    "File must be at least " + (min / KB) + " KB.");
        }

        if (size > max) {
            throw new IllegalArgumentException(
                    "File must not exceed " + (max / KB) + " KB.");
        }
    }

    private static String detectMimeType(byte[] content) {

        if (startsWith(content, JPEG_SIGNATURE)) {
            return "image/jpeg";
        }

        if (startsWith(content, PNG_SIGNATURE)) {
            return "image/png";
        }

        if (startsWith(content, PDF_SIGNATURE)) {
            return "application/pdf";
        }

        throw new IllegalArgumentException(
                "File content does not match an allowed file format.");
    }

    private static void validateExtensionMatchesContent(
            String extension,
            String mimeType) {

        boolean valid =
                (("jpg".equals(extension) || "jpeg".equals(extension))
                        && "image/jpeg".equals(mimeType))
                || ("png".equals(extension)
                        && "image/png".equals(mimeType))
                || ("pdf".equals(extension)
                        && "application/pdf".equals(mimeType));

        if (!valid) {
            throw new IllegalArgumentException(
                    "File extension does not match its actual content.");
        }
    }

    private static void validateImage(byte[] content) throws IOException {

        BufferedImage image = ImageIO.read(
                new ByteArrayInputStream(content));

        if (image == null) {
            throw new IllegalArgumentException(
                    "The uploaded image is invalid or corrupted.");
        }

        if (image.getWidth() <= 0 || image.getHeight() <= 0
                || image.getWidth() > 10000
                || image.getHeight() > 10000) {
            throw new IllegalArgumentException(
                    "Image dimensions are not permitted.");
        }
    }

    private static void validatePdf(byte[] content) {

        if (content.length < 20) {
            throw new IllegalArgumentException("Invalid PDF file.");
        }

        String pdf = new String(
                content,
                java.nio.charset.StandardCharsets.ISO_8859_1);

        int headerPosition = pdf.indexOf("%PDF-");

        if (headerPosition < 0 || headerPosition > 1024) {
            throw new IllegalArgumentException(
                    "Invalid PDF header.");
        }

        int tailStart = Math.max(0, pdf.length() - 2048);
        String tail = pdf.substring(tailStart);

        if (!tail.contains("%%EOF")) {
            throw new IllegalArgumentException(
                    "PDF file appears incomplete or corrupted.");
        }

        for (String marker : FORBIDDEN_PDF_MARKERS) {
            if (pdf.contains(marker)) {
                throw new IllegalArgumentException(
                        "PDF contains unsupported active content.");
            }
        }
    }

    private static boolean startsWith(
            byte[] data,
            byte[] signature) {

        if (data.length < signature.length) {
            return false;
        }

        for (int i = 0; i < signature.length; i++) {
            if (data[i] != signature[i]) {
                return false;
            }
        }

        return true;
    }

    public record ValidatedFile(
            String extension,
            String mimeType,
            byte[] content) {
    }
}
