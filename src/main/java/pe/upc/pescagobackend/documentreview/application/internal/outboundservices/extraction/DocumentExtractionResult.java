package pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction;

import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;

import java.util.List;

public record DocumentExtractionResult(List<ExtractedField> fields, ExtractionMetadata metadata) {

    public DocumentExtractionResult {
        fields = fields == null ? List.of() : List.copyOf(fields);
        if (metadata == null) {
            throw new IllegalArgumentException("Extraction metadata is required.");
        }
    }
}
