package pe.upc.pescagobackend.documentreview.interfaces.rest.transform;

import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource.DocumentObservationResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource.ExtractedFieldResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource.ExtractionResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource.ReviewDecisionResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.DocumentTypeResource;

import java.time.LocalDate;

public final class CarrierDocumentResourceFromEntityAssembler {

    private CarrierDocumentResourceFromEntityAssembler() {
    }

    public static CarrierDocumentResource toResource(CarrierDocument document, LocalDate today) {
        var file = document.getFile();
        var extraction = document.getExtraction();
        var decision = document.getDecision();
        return new CarrierDocumentResource(
                document.getId(),
                document.getCarrierId(),
                document.getVehicleId(),
                document.getDocumentType().name(),
                document.effectiveStatus(today).name(),
                document.getDocumentVersion(),
                file.getOriginalFilename(),
                file.getContentType(),
                file.getSizeBytes(),
                document.getExpiresAt(),
                document.getFields().stream()
                        .map(field -> new ExtractedFieldResource(
                                field.getFieldKey(),
                                field.effectiveValue(),
                                field.getExtractedValue(),
                                field.getCorrectedValue(),
                                field.getConfidence(),
                                field.isCorrected()))
                        .toList(),
                document.getObservations().stream()
                        .map(observation -> new DocumentObservationResource(
                                observation.getCode().name(),
                                observation.getSeverity().name(),
                                observation.getFieldKey(),
                                observation.getMessage()))
                        .toList(),
                extraction == null ? null : new ExtractionResource(
                        extraction.getExtractionEngine(),
                        extraction.getExtractionModel(),
                        extraction.getExtractionDurationMs(),
                        extraction.getExtractionError()),
                decision == null || decision.getDecisionType() == null ? null : new ReviewDecisionResource(
                        decision.getDecisionType().name(),
                        decision.getDecisionComment(),
                        decision.getDecidedAt()),
                document.getCreatedAt(),
                document.getUpdatedAt());
    }

    public static DocumentTypeResource toResource(DocumentType type) {
        return new DocumentTypeResource(
                type.name(),
                type.requiresVehicle(),
                type.expiryFieldKey().orElse(null),
                type.requiredFieldKeys());
    }
}
