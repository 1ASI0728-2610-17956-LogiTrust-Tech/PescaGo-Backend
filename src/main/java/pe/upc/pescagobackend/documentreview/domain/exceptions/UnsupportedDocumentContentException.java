package pe.upc.pescagobackend.documentreview.domain.exceptions;

/** Mapped to HTTP 415. Raised when the file bytes are not PDF, JPEG or PNG, whatever its name or declared type. */
public class UnsupportedDocumentContentException extends RuntimeException {

    public UnsupportedDocumentContentException() {
        super("Only PDF, JPG and PNG files are accepted.");
    }
}
