package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRulesEngine;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentRulesEngineTest {

    private final DocumentRulesEngine rules = new DocumentRulesEngine();

    @Test
    void completeDocumentHasNoObservations() {
        var values = Map.of("licenseNumber", "Q1", "holderName", "Ana", "category", "A-I", "validTo", "2030-01-01");

        assertThat(rules.evaluate(DocumentType.DRIVER_LICENSE, values)).isEmpty();
    }

    @Test
    void eachMissingOrBlankFieldIsReportedAsBlocking() {
        var values = new HashMap<String, String>();
        values.put("licenseNumber", "Q1");
        values.put("holderName", " ");
        values.put("category", null);

        var observations = rules.evaluate(DocumentType.DRIVER_LICENSE, values);

        assertThat(observations).extracting(DocumentObservation::getFieldKey)
                .containsExactly("holderName", "category", "validTo");
        assertThat(observations).allMatch(DocumentObservation::isBlocking)
                .extracting(DocumentObservation::getCode).containsOnly(ObservationCode.MISSING_FIELD);
    }
}
