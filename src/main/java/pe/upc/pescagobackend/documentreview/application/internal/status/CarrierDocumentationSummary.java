package pe.upc.pescagobackend.documentreview.application.internal.status;

import pe.upc.pescagobackend.documentreview.domain.model.enums.CarrierDocumentationStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * What an entrepreneur may see about a carrier's documents: status, scope (which types were reviewed)
 * and dates. No files, no extracted values, no personal data.
 */
public record CarrierDocumentationSummary(
        Long carrierId,
        CarrierDocumentationStatus status,
        List<ReviewedDocument> reviewedDocuments,
        Instant lastReviewedAt
) {
    public record ReviewedDocument(DocumentType documentType, Long vehicleId, LocalDate expiresAt, Instant reviewedAt) {
    }
}
