package pe.upc.pescagobackend.documentreview.application.internal.rules;

import org.springframework.stereotype.Component;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationSeverity;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Deterministic rules that turn extracted values into observations (design section 5).
 * Step 3 implements MISSING_FIELD; step 4 adds EXPIRED, EXPIRES_SOON, PLATE_MISMATCH,
 * INVALID_PLATE_FORMAT, LOW_CONFIDENCE and NAME_MISMATCH. Rules never decide: they only inform the reviewer.
 */
@Component
public class DocumentRulesEngine {

    /**
     * @param effectiveValues field key → value after carrier corrections (null/blank = missing)
     */
    public List<DocumentObservation> evaluate(DocumentType documentType, Map<String, String> effectiveValues) {
        var observations = new ArrayList<DocumentObservation>();
        for (var key : documentType.requiredFieldKeys()) {
            var value = effectiveValues.get(key);
            if (value == null || value.isBlank()) {
                observations.add(new DocumentObservation(
                        ObservationCode.MISSING_FIELD,
                        ObservationSeverity.BLOCKING,
                        key,
                        "Falta el campo obligatorio '" + key + "'."));
            }
        }
        return observations;
    }
}
