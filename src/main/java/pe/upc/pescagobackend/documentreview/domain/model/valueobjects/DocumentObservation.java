package pe.upc.pescagobackend.documentreview.domain.model.valueobjects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationSeverity;

/** An inconsistency detected by the deterministic rules (never by the reviewer). */
@Embeddable
public class DocumentObservation {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private ObservationCode code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ObservationSeverity severity;

    @Column(length = 50)
    private String fieldKey;

    @Column(nullable = false, length = 300)
    private String message;

    protected DocumentObservation() {
    }

    public DocumentObservation(ObservationCode code, ObservationSeverity severity, String fieldKey, String message) {
        if (code == null || severity == null) {
            throw new IllegalArgumentException("Observation code and severity are required.");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Observation message cannot be blank.");
        }
        this.code = code;
        this.severity = severity;
        this.fieldKey = fieldKey;
        this.message = message;
    }

    public boolean isBlocking() {
        return severity == ObservationSeverity.BLOCKING;
    }

    public ObservationCode getCode() { return code; }
    public ObservationSeverity getSeverity() { return severity; }
    public String getFieldKey() { return fieldKey; }
    public String getMessage() { return message; }
}
