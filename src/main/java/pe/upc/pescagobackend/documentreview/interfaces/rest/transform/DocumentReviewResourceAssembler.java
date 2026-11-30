package pe.upc.pescagobackend.documentreview.interfaces.rest.transform;

import pe.upc.pescagobackend.documentreview.application.internal.status.CarrierDocumentationSummary;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentationStatusResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentationStatusResource.ReviewedDocumentResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.DocumentReviewEventResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.ReviewQueueItemResource;

import java.time.LocalDate;

public final class DocumentReviewResourceAssembler {

    private DocumentReviewResourceAssembler() {
    }

    public static ReviewQueueItemResource toQueueItem(CarrierDocument document, String carrierName, String vehiclePlate,
                                                      LocalDate today) {
        return new ReviewQueueItemResource(
                document.getId(),
                document.getCarrierId(),
                carrierName,
                document.getVehicleId(),
                vehiclePlate,
                document.getDocumentType().name(),
                document.effectiveStatus(today).name(),
                document.getDocumentVersion(),
                document.getObservations().stream().filter(DocumentObservation::isBlocking).count(),
                document.getObservations().size(),
                document.getExtraction() == null ? null : document.getExtraction().getExtractionEngine(),
                document.getCreatedAt());
    }

    public static DocumentReviewEventResource toResource(DocumentReviewEvent event) {
        return new DocumentReviewEventResource(
                event.getAction().name(),
                event.getFromStatus() == null ? null : event.getFromStatus().name(),
                event.getToStatus().name(),
                event.getActorRole() == null ? "SYSTEM" : event.getActorRole().name(),
                event.getDetail(),
                event.getOccurredAt());
    }

    public static CarrierDocumentationStatusResource toResource(CarrierDocumentationSummary summary) {
        return new CarrierDocumentationStatusResource(
                summary.carrierId(),
                summary.status().name(),
                summary.reviewedDocuments().stream()
                        .map(document -> new ReviewedDocumentResource(
                                document.documentType().name(),
                                document.vehicleId(),
                                document.expiresAt(),
                                document.reviewedAt()))
                        .toList(),
                summary.lastReviewedAt(),
                CarrierDocumentationStatusResource.NOTICE);
    }
}
