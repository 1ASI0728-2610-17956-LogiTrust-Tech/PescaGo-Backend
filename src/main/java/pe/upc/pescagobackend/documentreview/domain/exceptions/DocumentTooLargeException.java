package pe.upc.pescagobackend.documentreview.domain.exceptions;

/** Mapped to HTTP 413. */
public class DocumentTooLargeException extends RuntimeException {

    public DocumentTooLargeException(long maxBytes) {
        super("File exceeds the maximum size of " + (maxBytes / (1024 * 1024)) + " MB.");
    }
}
