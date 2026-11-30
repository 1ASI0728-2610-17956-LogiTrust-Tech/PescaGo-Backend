package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

/** Example: {"fields": {"validTo": "2027-06-15", "insurer": "Rimac"}}. A blank value removes a previous correction. */
public record CorrectDocumentFieldsResource(@NotEmpty Map<String, String> fields) {
}
