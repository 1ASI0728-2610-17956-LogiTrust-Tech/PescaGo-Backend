package pe.upc.pescagobackend.documentreview.domain.exceptions;

/** Mapped to HTTP 404. Also used when the resource exists but belongs to another carrier (no ownership leak). */
public class DocumentVehicleNotFoundException extends RuntimeException {

    public DocumentVehicleNotFoundException() {
        super("Vehicle not found for this carrier.");
    }
}
