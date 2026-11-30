package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import java.util.List;

/** Lets the frontend build the upload form without hard-coding the rules of each type. */
public record DocumentTypeResource(String type, boolean requiresVehicle, String expiryField, List<String> requiredFields) {
}
