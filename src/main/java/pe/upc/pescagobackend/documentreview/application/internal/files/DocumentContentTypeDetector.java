package pe.upc.pescagobackend.documentreview.application.internal.files;

import pe.upc.pescagobackend.documentreview.domain.exceptions.UnsupportedDocumentContentException;

/**
 * Detects the real file type from its first bytes ("magic numbers"). The filename extension and the
 * Content-Type sent by the client are ignored on purpose: both are trivial to fake.
 */
public final class DocumentContentTypeDetector {

    private static final byte[] PDF = {0x25, 0x50, 0x44, 0x46, 0x2D};                       // %PDF-
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private DocumentContentTypeDetector() {
    }

    public static String detect(byte[] content) {
        if (startsWith(content, PDF)) return "application/pdf";
        if (startsWith(content, JPEG)) return "image/jpeg";
        if (startsWith(content, PNG)) return "image/png";
        throw new UnsupportedDocumentContentException();
    }

    public static String extensionFor(String contentType) {
        return switch (contentType) {
            case "application/pdf" -> "pdf";
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            default -> throw new UnsupportedDocumentContentException();
        };
    }

    private static boolean startsWith(byte[] content, byte[] prefix) {
        if (content == null || content.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
