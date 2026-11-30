package pe.upc.pescagobackend.documentreview.domain.exceptions;

/** Mapped to HTTP 404. Also used when the resource exists but belongs to another carrier (no ownership leak). */
public class DocumentNotFoundException extends RuntimeException {

    public DocumentNotFoundException() {
        super("Document not found.");
    }
}
