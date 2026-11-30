package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** HU-02 / CA-7: status, scope and dates only. */
public record CarrierDocumentationStatusResource(
        Long carrierId,
        String status,
        List<ReviewedDocumentResource> reviewedDocuments,
        Instant lastReviewedAt,
        String notice
) {
    public static final String NOTICE =
            "Revisión documental realizada por PescaGo con apoyo de IA y validada por una persona. "
                    + "No reemplaza una certificación oficial.";

    public record ReviewedDocumentResource(String documentType, Long vehicleId, LocalDate expiresAt, Instant reviewedAt) {
    }
}
