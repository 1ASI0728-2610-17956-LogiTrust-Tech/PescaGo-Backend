package pe.upc.pescagobackend.documentreview.application.internal.status;

import pe.upc.pescagobackend.documentreview.application.internal.status.CarrierDocumentationSummary.ReviewedDocument;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.enums.CarrierDocumentationStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** Pure function: carrier documents (all versions) → HU-02 summary. Design section 4. */
public final class CarrierDocumentationStatusCalculator {

    private static final Set<DocumentStatus> PROBLEMS =
            EnumSet.of(DocumentStatus.OBSERVED, DocumentStatus.REJECTED, DocumentStatus.ILLEGIBLE, DocumentStatus.EXPIRED);
    private static final Set<DocumentStatus> WAITING = EnumSet.of(DocumentStatus.UPLOADED, DocumentStatus.PENDING_REVIEW);

    private CarrierDocumentationStatusCalculator() {
    }

    public static CarrierDocumentationSummary summarize(Long carrierId, Collection<CarrierDocument> documents, LocalDate today) {
        var latest = LatestDocumentVersions.of(documents);
        var statuses = latest.stream().map(document -> document.effectiveStatus(today)).toList();

        CarrierDocumentationStatus status;
        if (latest.isEmpty()) {
            status = CarrierDocumentationStatus.NO_DOCUMENTS;
        } else if (statuses.stream().anyMatch(PROBLEMS::contains)) {
            status = CarrierDocumentationStatus.WITH_OBSERVATIONS;
        } else if (statuses.stream().anyMatch(WAITING::contains)) {
            status = CarrierDocumentationStatus.IN_REVIEW;
        } else {
            status = CarrierDocumentationStatus.REVIEWED;
        }

        var reviewed = latest.stream()
                .filter(document -> document.effectiveStatus(today) == DocumentStatus.APPROVED)
                .map(document -> new ReviewedDocument(
                        document.getDocumentType(),
                        document.getVehicleId(),
                        document.getExpiresAt(),
                        document.getDecision() == null ? null : document.getDecision().getDecidedAt()))
                .sorted(Comparator.comparing(ReviewedDocument::documentType))
                .toList();
        Instant lastReviewedAt = reviewed.stream()
                .map(ReviewedDocument::reviewedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
        return new CarrierDocumentationSummary(carrierId, status, reviewed, lastReviewedAt);
    }
}
