package pe.upc.pescagobackend.documentreview.domain.exceptions;

/** Mapped to HTTP 404 by the documentreview REST layer. */
public class CarrierNotFoundException extends RuntimeException {

    public CarrierNotFoundException() {
        super("Carrier not found.");
    }
}
