package pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction;

import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;

import java.util.List;

/**
 * @param documentTypeMatches false when the engine says the file is not the declared type
 *                            (e.g. a DNI uploaded as SOAT). Becomes a WRONG_DOCUMENT_TYPE observation.
 */
public record DocumentExtractionResult(List<ExtractedField> fields, ExtractionMetadata metadata, boolean documentTypeMatches) {

    public DocumentExtractionResult {
        fields = fields == null ? List.of() : List.copyOf(fields);
        if (metadata == null) {
            throw new IllegalArgumentException("Extraction metadata is required.");
        }
    }

    public DocumentExtractionResult(List<ExtractedField> fields, ExtractionMetadata metadata) {
        this(fields, metadata, true);
    }
}
