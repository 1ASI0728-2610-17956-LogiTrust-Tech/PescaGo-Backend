package pe.upc.pescagobackend.documentreview.domain.model.commands;

import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;

public record UploadCarrierDocumentCommand(
        Long carrierId,
        Long vehicleId,
        Long uploadedByUserId,
        DocumentType documentType,
        StoredFile file,
        int documentVersion
) {
}
