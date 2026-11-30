package pe.upc.pescagobackend.documentreview.infrastructure.extraction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionPort;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionResult;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Deterministic extractor that does NOT read the file. It returns obviously fake values so the whole
 * flow (upload → review → correction) can be exercised without an AI key. Replaced in step 4 by the
 * vision LLM adapter ({@code AI_EXTRACTION_PROVIDER=gemini}).
 */
@Component
@ConditionalOnProperty(name = "pescago.extraction.provider", havingValue = "fake", matchIfMissing = true)
public class FakeDocumentExtractionAdapter implements DocumentExtractionPort {

    public static final String ENGINE = "fake";
    public static final String MODEL = "fake-v1";
    private static final double CONFIDENCE = 0.95;
    private static final Logger log = LoggerFactory.getLogger(FakeDocumentExtractionAdapter.class);

    private final Clock clock;

    public FakeDocumentExtractionAdapter() {
        this(Clock.systemDefaultZone());
    }

    FakeDocumentExtractionAdapter(Clock clock) {
        this.clock = clock;
        log.warn("Document extraction: FAKE engine (values are placeholders, the file is not read).");
    }

    @Override
    public DocumentExtractionResult extract(DocumentType documentType, byte[] content, String contentType) {
        var today = LocalDate.now(clock);
        var samples = Map.ofEntries(
                Map.entry("plate", "ABC-123"),
                Map.entry("policyNumber", "DEMO-POLIZA-0001"),
                Map.entry("insurer", "Aseguradora Demo"),
                Map.entry("validFrom", today.toString()),
                Map.entry("validTo", today.plusYears(1).toString()),
                Map.entry("brand", "Marca Demo"),
                Map.entry("model", "Modelo Demo"),
                Map.entry("ownerName", "Titular Demo"),
                Map.entry("ownerDocument", "00000000"),
                Map.entry("licenseNumber", "Q00000000"),
                Map.entry("holderName", "Conductor Demo"),
                Map.entry("category", "A-IIb"),
                Map.entry("certificateNumber", "DEMO-CERT-0001"),
                Map.entry("issuer", "Entidad Demo"));

        List<ExtractedField> fields = documentType.requiredFieldKeys().stream()
                .map(key -> new ExtractedField(key, samples.getOrDefault(key, "DEMO"), CONFIDENCE))
                .toList();
        return new DocumentExtractionResult(fields, ExtractionMetadata.success(ENGINE, MODEL, 0L));
    }
}
