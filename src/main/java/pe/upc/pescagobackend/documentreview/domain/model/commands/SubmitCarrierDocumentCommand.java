package pe.upc.pescagobackend.documentreview.domain.model.commands;

import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;

/** What the carrier sends: the raw file plus its declared type and (for vehicle-bound types) the vehicle. */
public record SubmitCarrierDocumentCommand(
        Long carrierId,
        Long actorUserId,
        DocumentType documentType,
        Long vehicleId,
        String originalFilename,
        byte[] content
) {
}
