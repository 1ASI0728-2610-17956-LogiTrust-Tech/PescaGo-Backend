package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.documentreview.domain.exceptions.InvalidDocumentTransitionException;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.UploadCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationSeverity;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CarrierDocumentTest {

    private static final String SHA = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-11-29T20:00:00Z");

    @Test
    void newDocumentStartsUploaded() {
        var document = soat();

        assertThat(document.getStatus()).isEqualTo(DocumentStatus.UPLOADED);
        assertThat(document.getDocumentVersion()).isEqualTo(1);
        assertThat(document.getFields()).isEmpty();
        assertThat(document.getDecision()).isNull();
    }

    @Test
    void vehicleBoundTypesRequireVehicle() {
        assertThatThrownBy(() -> new CarrierDocument(command(DocumentType.SOAT, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Vehicle id");
    }

    @Test
    void driverLicenseMustNotHaveVehicle() {
        assertThatThrownBy(() -> new CarrierDocument(command(DocumentType.DRIVER_LICENSE, 5L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be linked");
    }

    @Test
    void storedFileRejectsForbiddenContentType() {
        assertThatThrownBy(() -> new StoredFile("doc.exe", "application/x-msdownload", 10, "k", SHA))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void successfulExtractionMovesToPendingReviewAndReadsExpiry() {
        var document = soat();

        document.recordExtractionSuccess(soatFields("2027-03-31"), List.of(), engine());

        assertThat(document.getStatus()).isEqualTo(DocumentStatus.PENDING_REVIEW);
        assertThat(document.getExpiresAt()).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(document.getFields()).hasSize(5);
    }

    @Test
    void extractionNeverApprovesEvenWithoutObservations() {
        var document = soat();

        document.recordExtractionSuccess(soatFields("2027-03-31"), List.of(), engine());

        assertThat(document.getStatus()).isNotEqualTo(DocumentStatus.APPROVED);
        assertThat(document.getDecision()).isNull();
    }

    @Test
    void extractionRejectsFieldsForeignToTheDocumentType() {
        var document = soat();
        var fields = List.of(new ExtractedField("licenseNumber", "Q123", 0.9));

        assertThatThrownBy(() -> document.recordExtractionSuccess(fields, List.of(), engine()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("licenseNumber");
    }

    @Test
    void failedExtractionMarksIllegible() {
        var document = soat();

        document.recordExtractionFailure(ExtractionMetadata.failure("fake", null, 120L, "Unreadable image"));

        assertThat(document.getStatus()).isEqualTo(DocumentStatus.ILLEGIBLE);
        assertThat(document.getExtraction().getExtractionError()).isEqualTo("Unreadable image");
    }

    @Test
    void reviewerCannotDecideBeforeExtraction() {
        var document = soat();

        assertThatThrownBy(() -> document.decide(9L, ReviewDecisionType.APPROVED, null, NOW))
                .isInstanceOf(InvalidDocumentTransitionException.class);
    }

    @Test
    void reviewerApprovesCleanDocument() {
        var document = extractedSoat(List.of());

        document.decide(9L, ReviewDecisionType.APPROVED, null, NOW);

        assertThat(document.getStatus()).isEqualTo(DocumentStatus.APPROVED);
        assertThat(document.getDecision().getReviewerUserId()).isEqualTo(9L);
        assertThat(document.getDecision().getDecidedAt()).isEqualTo(NOW);
    }

    @Test
    void observeAndRejectRequireComment() {
        var document = extractedSoat(List.of());

        assertThatThrownBy(() -> document.decide(9L, ReviewDecisionType.OBSERVED, " ", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> document.decide(9L, ReviewDecisionType.REJECTED, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(document.getStatus()).isEqualTo(DocumentStatus.PENDING_REVIEW);
    }

    @Test
    void approvingWithBlockingObservationRequiresJustification() {
        var document = extractedSoat(List.of(new DocumentObservation(
                ObservationCode.PLATE_MISMATCH, ObservationSeverity.BLOCKING, "plate", "Placa distinta a la flota")));

        assertThatThrownBy(() -> document.decide(9L, ReviewDecisionType.APPROVED, null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("justification");

        document.decide(9L, ReviewDecisionType.APPROVED, "La IA leyó mal la placa; verificado en el archivo.", NOW);
        assertThat(document.getStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void carrierCorrectsObservedDocumentAndReturnsToReview() {
        var document = extractedSoat(List.of());
        document.decide(9L, ReviewDecisionType.OBSERVED, "La fecha de vencimiento no es legible", NOW);

        document.correctFields(3L, Map.of("validTo", "15/06/2027"), List.of());

        assertThat(document.getStatus()).isEqualTo(DocumentStatus.PENDING_REVIEW);
        assertThat(document.getExpiresAt()).isEqualTo(LocalDate.of(2027, 6, 15));
        var validTo = document.getFields().stream().filter(f -> f.getFieldKey().equals("validTo")).findFirst().orElseThrow();
        assertThat(validTo.getExtractedValue()).isEqualTo("2027-03-31");
        assertThat(validTo.effectiveValue()).isEqualTo("15/06/2027");
    }

    @Test
    void carrierCanAddFieldTheEngineMissed() {
        var document = soat();
        document.recordExtractionSuccess(List.of(new ExtractedField("plate", "ABC-123", 0.95)), List.of(), engine());

        document.correctFields(3L, Map.of("insurer", "Rimac"), List.of());

        assertThat(document.getFields()).extracting(ExtractedField::getFieldKey).contains("plate", "insurer");
    }

    @Test
    void approvedDocumentCannotBeCorrected() {
        var document = extractedSoat(List.of());
        document.decide(9L, ReviewDecisionType.APPROVED, null, NOW);

        assertThatThrownBy(() -> document.correctFields(3L, Map.of("plate", "XYZ-999"), List.of()))
                .isInstanceOf(InvalidDocumentTransitionException.class);
    }

    @Test
    void approvedDocumentPastExpiryIsReportedExpired() {
        var document = extractedSoat(List.of());
        document.decide(9L, ReviewDecisionType.APPROVED, null, NOW);

        assertThat(document.effectiveStatus(LocalDate.of(2027, 3, 31))).isEqualTo(DocumentStatus.APPROVED);
        assertThat(document.effectiveStatus(LocalDate.of(2027, 4, 1))).isEqualTo(DocumentStatus.EXPIRED);
        assertThat(document.getStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void unparseableExpiryLeavesExpiresAtEmpty() {
        var document = soat();

        document.recordExtractionSuccess(soatFields("marzo 2027"), List.of(), engine());

        assertThat(document.getExpiresAt()).isNull();
    }

    // ------------------------------------------------------------------ helpers

    @Test
    void newerVersionSupersedesAnOpenVersion() {
        var document = soat();
        document.recordExtractionSuccess(soatFields("2027-03-31"), List.of(), engine());

        document.supersede(2, 7L);

        assertThat(document.getStatus()).isEqualTo(DocumentStatus.SUPERSEDED);
        assertThatThrownBy(() -> document.decide(9L, ReviewDecisionType.APPROVED, null, NOW))
                .isInstanceOf(InvalidDocumentTransitionException.class);
        assertThatThrownBy(() -> document.correctFields(7L, Map.of("insurer", "Otra"), List.of()))
                .isInstanceOf(InvalidDocumentTransitionException.class);
    }

    @Test
    void decidedVersionsAreNeverSupersededAndOnlyNewerVersionsCanSupersede() {
        var approved = soat();
        approved.recordExtractionSuccess(soatFields("2027-03-31"), List.of(), engine());
        approved.decide(9L, ReviewDecisionType.APPROVED, null, NOW);

        assertThatThrownBy(() -> approved.supersede(2, 7L))
                .isInstanceOf(InvalidDocumentTransitionException.class);
        assertThatThrownBy(() -> soat().supersede(1, 7L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static CarrierDocument soat() {
        return new CarrierDocument(command(DocumentType.SOAT, 5L));
    }

    private static CarrierDocument extractedSoat(List<DocumentObservation> observations) {
        var document = soat();
        document.recordExtractionSuccess(soatFields("2027-03-31"), observations, engine());
        return document;
    }

    private static UploadCarrierDocumentCommand command(DocumentType type, Long vehicleId) {
        var file = new StoredFile("soat.pdf", "application/pdf", 2048, "carriers/1/soat-v1.pdf", SHA);
        return new UploadCarrierDocumentCommand(1L, vehicleId, 3L, type, file, 1);
    }

    private static List<ExtractedField> soatFields(String validTo) {
        return List.of(
                new ExtractedField("plate", "ABC-123", 0.97),
                new ExtractedField("policyNumber", "POL-0001", 0.92),
                new ExtractedField("insurer", "Rimac", 0.88),
                new ExtractedField("validFrom", "2026-03-31", 0.90),
                new ExtractedField("validTo", validTo, 0.90));
    }

    private static ExtractionMetadata engine() {
        return ExtractionMetadata.success("fake", "fake-v1", 150L);
    }
}
