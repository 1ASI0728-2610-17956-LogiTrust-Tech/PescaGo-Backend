package pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage;

/** Storage provider failure. Messages must never contain credentials or document content. Mapped to HTTP 502. */
public class DocumentStorageException extends RuntimeException {

    public DocumentStorageException(String message) {
        super(message);
    }

    public DocumentStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
