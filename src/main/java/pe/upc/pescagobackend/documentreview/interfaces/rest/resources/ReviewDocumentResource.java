package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

/**
 * HU-08b reviewer detail: the document plus the context a reviewer needs to compare it
 * (who uploaded it and the plate registered for the vehicle). Only exposed to reviewers.
 */
public record ReviewDocumentResource(CarrierDocumentResource document, String carrierName, String vehiclePlate) {
}
