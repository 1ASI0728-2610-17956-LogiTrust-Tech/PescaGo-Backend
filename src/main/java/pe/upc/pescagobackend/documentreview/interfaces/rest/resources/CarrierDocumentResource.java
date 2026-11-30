package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;

/** Response for HU-08 documents. Never exposes the storage key. */
public record CarrierDocumentResource(
        Long id,
        Long carrierId,
        Long vehicleId,
        String documentType,
        String status,
        int documentVersion,
        String originalFilename,
        String contentType,
        long sizeBytes,
        LocalDate expiresAt,
        List<ExtractedFieldResource> fields,
        List<DocumentObservationResource> observations,
        ExtractionResource extraction,
        ReviewDecisionResource decision,
        Date createdAt,
        Date updatedAt
) {
    public record ExtractedFieldResource(String key, String value, String extractedValue, String correctedValue,
                                         Double confidence, boolean corrected) {
    }

    public record DocumentObservationResource(String code, String severity, String fieldKey, String message) {
    }

    public record ExtractionResource(String engine, String model, Long durationMs, String error) {
    }

    public record ReviewDecisionResource(String decision, String comment, Instant decidedAt) {
    }
}
