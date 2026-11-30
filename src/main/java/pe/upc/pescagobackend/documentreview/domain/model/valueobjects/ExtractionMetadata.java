package pe.upc.pescagobackend.documentreview.domain.model.valueobjects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Which engine extracted the document, how long it took and, on failure, a sanitized error (never document content). */
@Embeddable
public class ExtractionMetadata {

    @Column(length = 50)
    private String extractionEngine;

    @Column(length = 100)
    private String extractionModel;

    private Long extractionDurationMs;

    @Column(length = 500)
    private String extractionError;

    protected ExtractionMetadata() {
    }

    public ExtractionMetadata(String engine, String model, Long durationMs, String error) {
        if (engine == null || engine.isBlank()) {
            throw new IllegalArgumentException("Extraction engine cannot be blank.");
        }
        if (durationMs != null && durationMs < 0) {
            throw new IllegalArgumentException("Extraction duration cannot be negative.");
        }
        this.extractionEngine = engine;
        this.extractionModel = model;
        this.extractionDurationMs = durationMs;
        this.extractionError = error == null ? null : truncate(error, 500);
    }

    public static ExtractionMetadata success(String engine, String model, long durationMs) {
        return new ExtractionMetadata(engine, model, durationMs, null);
    }

    public static ExtractionMetadata failure(String engine, String model, Long durationMs, String error) {
        if (error == null || error.isBlank()) {
            throw new IllegalArgumentException("A failed extraction must describe its error.");
        }
        return new ExtractionMetadata(engine, model, durationMs, error);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    public String getExtractionEngine() { return extractionEngine; }
    public String getExtractionModel() { return extractionModel; }
    public Long getExtractionDurationMs() { return extractionDurationMs; }
    public String getExtractionError() { return extractionError; }
}
