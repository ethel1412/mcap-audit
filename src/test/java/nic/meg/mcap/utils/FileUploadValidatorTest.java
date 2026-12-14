
package nic.meg.mcap.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FileUploadValidatorTest {

    private byte[] createPng() throws Exception {
        BufferedImage image =
                new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);

        byte[] png = output.toByteArray();

        // Pad to the Photo minimum size for this test.
        byte[] padded = new byte[10 * 1024];
        System.arraycopy(png, 0, padded, 0, png.length);

        return padded;
    }

    @Test
    void acceptsValidPngPhoto() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "documentFile",
                "photo.png",
                "image/png",
                createPng());

        var result = FileUploadValidator.validate(file, "Photo");

        assertEquals("png", result.extension());
        assertEquals("image/png", result.mimeType());
    }

    @Test
    void rejectsExecutableRenamedAsPng() {
        byte[] executable = {
                0x4D, 0x5A, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00
        };

        MockMultipartFile file = new MockMultipartFile(
                "documentFile",
                "malware.png",
                "image/png",
                executable);

        assertThrows(
                IllegalArgumentException.class,
                () -> FileUploadValidator.validate(file, "Photo"));
    }

    @Test
    void rejectsDoubleExtension() {
        MockMultipartFile file = new MockMultipartFile(
                "documentFile",
                "malware.exe.png",
                "image/png",
                new byte[10 * 1024]);

        assertThrows(
                IllegalArgumentException.class,
                () -> FileUploadValidator.validate(file, "Photo"));
    }

    @Test
    void rejectsOversizedPhoto() throws Exception {
        byte[] png = createPng();
        byte[] oversized = new byte[201 * 1024];
        System.arraycopy(png, 0, oversized, 0, png.length);

        MockMultipartFile file = new MockMultipartFile(
                "documentFile",
                "photo.png",
                "image/png",
                oversized);

        assertThrows(
                IllegalArgumentException.class,
                () -> FileUploadValidator.validate(file, "Photo"));
    }

    @Test
    void rejectsPdfForSignature() {
        MockMultipartFile file = new MockMultipartFile(
                "documentFile",
                "signature.pdf",
                "application/pdf",
                new byte[10 * 1024]);

        assertThrows(
                IllegalArgumentException.class,
                () -> FileUploadValidator.validate(file, "Signature"));
    }

    @Test
    void rejectsEmptyFile() {
        MockMultipartFile file = new MockMultipartFile(
                "documentFile",
                "empty.pdf",
                "application/pdf",
                new byte[0]);

        assertThrows(
                IllegalArgumentException.class,
                () -> FileUploadValidator.validate(file, "ClassX_Marksheet"));
    }
}
