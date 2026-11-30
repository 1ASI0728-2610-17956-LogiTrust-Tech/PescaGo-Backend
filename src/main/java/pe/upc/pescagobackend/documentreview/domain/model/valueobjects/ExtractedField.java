package pe.upc.pescagobackend.documentreview.domain.model.valueobjects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** A field read from the document by the extraction engine, optionally corrected by the carrier. */
@Embeddable
public class ExtractedField {

    @Column(nullable = false, length = 50)
    private String fieldKey;

    @Column(length = 255)
    private String extractedValue;

    /** 0.0 – 1.0; null when the engine does not report confidence. */
    private Double confidence;

    @Column(length = 255)
    private String correctedValue;

    protected ExtractedField() {
    }

    public ExtractedField(String fieldKey, String extractedValue, Double confidence) {
        if (fieldKey == null || fieldKey.isBlank()) {
            throw new IllegalArgumentException("Field key cannot be blank.");
        }
        if (confidence != null && (confidence < 0.0 || confidence > 1.0)) {
            throw new IllegalArgumentException("Confidence must be between 0 and 1.");
        }
        this.fieldKey = fieldKey;
        this.extractedValue = blankToNull(extractedValue);
        this.confidence = confidence;
    }

    /** Value to use for rules and display: the carrier's correction wins over the extraction. */
    public String effectiveValue() {
        return correctedValue != null ? correctedValue : extractedValue;
    }

    public boolean isCorrected() {
        return correctedValue != null;
    }

    void applyCorrection(String value) {
        this.correctedValue = blankToNull(value);
    }

    /** Package-private factory used by the aggregate when the carrier adds a field the engine missed. */
    static ExtractedField manual(String fieldKey, String value) {
        var field = new ExtractedField(fieldKey, null, null);
        field.applyCorrection(value);
        return field;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public String getFieldKey() { return fieldKey; }
    public String getExtractedValue() { return extractedValue; }
    public Double getConfidence() { return confidence; }
    public String getCorrectedValue() { return correctedValue; }
}
