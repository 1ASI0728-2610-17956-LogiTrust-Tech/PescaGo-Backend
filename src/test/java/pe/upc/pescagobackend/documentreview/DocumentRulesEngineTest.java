package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRuleContext;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRuleContext.FieldValue;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRulesEngine;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationSeverity;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentRulesEngineTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private final DocumentRulesEngine rules = new DocumentRulesEngine();

    @Test
    void cleanSoatHasNoObservations() {
        assertThat(rules.evaluate(soat("ABC-123", "2027-06-30", 0.95))).isEmpty();
    }

    @Test
    void missingOrBlankFieldsAreBlocking() {
        var fields = new ArrayList<FieldValue>();
        fields.add(new FieldValue("licenseNumber", "Q1", 0.9, false));
        fields.add(new FieldValue("holderName", " ", 0.9, false));
        var context = new DocumentRuleContext(DocumentType.DRIVER_LICENSE, fields, null, null, true, TODAY);

        var observations = rules.evaluate(context);

        assertThat(codes(observations)).containsOnly(ObservationCode.MISSING_FIELD);
        assertThat(observations).extracting(DocumentObservation::getFieldKey)
                .containsExactly("holderName", "category", "validTo");
        assertThat(observations).allMatch(DocumentObservation::isBlocking);
    }

    @Test
    void expiredDocumentIsBlocking() {
        var observations = rules.evaluate(soat("ABC-123", "2026-11-28", 0.95));

        assertThat(single(observations, ObservationCode.EXPIRED).getSeverity()).isEqualTo(ObservationSeverity.BLOCKING);
        assertThat(single(observations, ObservationCode.EXPIRED).getMessage()).contains("28/11/2026");
    }

    @Test
    void expiringTodayIsStillValidButWarned() {
        assertThat(codes(rules.evaluate(soat("ABC-123", "2026-11-29", 0.95)))).containsExactly(ObservationCode.EXPIRES_SOON);
    }

    @Test
    void expiresSoonWindowIsThirtyDays() {
        assertThat(codes(rules.evaluate(soat("ABC-123", "2026-12-29", 0.95)))).containsExactly(ObservationCode.EXPIRES_SOON);
        assertThat(rules.evaluate(soat("ABC-123", "2026-12-30", 0.95))).isEmpty();
    }

    @Test
    void acceptsPeruvianDateFormat() {
        assertThat(rules.evaluate(soat("ABC-123", "30/06/2027", 0.95))).isEmpty();
    }

    @Test
    void unreadableDateIsBlocking() {
        var observations = rules.evaluate(soat("ABC-123", "junio 2027", 0.95));

        assertThat(single(observations, ObservationCode.INVALID_DATE).getFieldKey()).isEqualTo("validTo");
    }

    @Test
    void plateMismatchIgnoresCaseSpacesAndHyphens() {
        assertThat(rules.evaluate(soat("abc 123", "2027-06-30", 0.95))).isEmpty();
        assertThat(rules.evaluate(soat("ABC123", "2027-06-30", 0.95))).isEmpty();

        var observations = rules.evaluate(soat("XYZ-999", "2027-06-30", 0.95));
        assertThat(single(observations, ObservationCode.PLATE_MISMATCH).isBlocking()).isTrue();
        assertThat(single(observations, ObservationCode.PLATE_MISMATCH).getMessage()).contains("XYZ-999").contains("ABC-123");
    }

    @Test
    void oddPlateFormatIsOnlyAWarning() {
        var context = soatContext("PLACA-X", "2027-06-30", 0.95, null);

        var observations = rules.evaluate(context);

        assertThat(single(observations, ObservationCode.INVALID_PLATE_FORMAT).getSeverity()).isEqualTo(ObservationSeverity.WARNING);
        assertThat(codes(observations)).doesNotContain(ObservationCode.PLATE_MISMATCH);
    }

    @Test
    void lowConfidenceIsWarnedUnlessCarrierCorrectedIt() {
        assertThat(codes(rules.evaluate(soat("ABC-123", "2027-06-30", 0.40))))
                .containsOnly(ObservationCode.LOW_CONFIDENCE).hasSize(5);

        var corrected = new DocumentRuleContext(DocumentType.DRIVER_LICENSE, List.of(
                new FieldValue("licenseNumber", "Q1", 0.30, true),
                new FieldValue("holderName", "Ana", 0.95, false),
                new FieldValue("category", "A-I", null, false),
                new FieldValue("validTo", "2030-01-01", 0.95, false)), null, null, true, TODAY);
        assertThat(rules.evaluate(corrected)).isEmpty();
    }

    @Test
    void ownerNameMismatchIsInformativeOnly() {
        var registration = new DocumentRuleContext(DocumentType.VEHICLE_REGISTRATION, List.of(
                new FieldValue("plate", "ABC-123", 0.95, false),
                new FieldValue("brand", "Volvo", 0.95, false),
                new FieldValue("model", "FH", 0.95, false),
                new FieldValue("ownerName", "Juan Pérez", 0.95, false),
                new FieldValue("ownerDocument", "12345678", 0.95, false)), "ABC-123", "Transportes del Mar SAC", true, TODAY);

        var observations = rules.evaluate(registration);

        assertThat(single(observations, ObservationCode.NAME_MISMATCH).getSeverity()).isEqualTo(ObservationSeverity.INFO);
    }

    @Test
    void ownerNameMatchIgnoresAccentsAndCase() {
        var registration = new DocumentRuleContext(DocumentType.VEHICLE_REGISTRATION, List.of(
                new FieldValue("plate", "ABC-123", 0.95, false),
                new FieldValue("brand", "Volvo", 0.95, false),
                new FieldValue("model", "FH", 0.95, false),
                new FieldValue("ownerName", "TRANSPORTES DEL MAR S.A.C.", 0.95, false),
                new FieldValue("ownerDocument", "20123456789", 0.95, false)), "ABC-123", "Transportes del Már", true, TODAY);

        assertThat(rules.evaluate(registration)).isEmpty();
    }

    @Test
    void wrongDocumentTypeIsBlocking() {
        var context = new DocumentRuleContext(DocumentType.SOAT, soatFields("ABC-123", "2027-06-30", 0.95),
                "ABC-123", null, false, TODAY);

        assertThat(single(rules.evaluate(context), ObservationCode.WRONG_DOCUMENT_TYPE).isBlocking()).isTrue();
    }

    // ------------------------------------------------------------------ helpers

    private static DocumentRuleContext soat(String plate, String validTo, double confidence) {
        return soatContext(plate, validTo, confidence, "ABC-123");
    }

    private static DocumentRuleContext soatContext(String plate, String validTo, double confidence, String vehiclePlate) {
        return new DocumentRuleContext(DocumentType.SOAT, soatFields(plate, validTo, confidence), vehiclePlate, null, true, TODAY);
    }

    private static List<FieldValue> soatFields(String plate, String validTo, double confidence) {
        return List.of(
                new FieldValue("plate", plate, confidence, false),
                new FieldValue("policyNumber", "POL-1", confidence, false),
                new FieldValue("insurer", "Rimac", confidence, false),
                new FieldValue("validFrom", "2026-06-30", confidence, false),
                new FieldValue("validTo", validTo, confidence, false));
    }

    private static List<ObservationCode> codes(List<DocumentObservation> observations) {
        return observations.stream().map(DocumentObservation::getCode).toList();
    }

    private static DocumentObservation single(List<DocumentObservation> observations, ObservationCode code) {
        var matching = observations.stream().filter(o -> o.getCode() == code).toList();
        assertThat(matching).as("observations with code " + code).hasSize(1);
        return matching.get(0);
    }
}
