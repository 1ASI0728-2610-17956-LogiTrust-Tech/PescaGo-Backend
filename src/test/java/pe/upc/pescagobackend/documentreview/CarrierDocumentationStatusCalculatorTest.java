package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.documentreview.application.internal.status.CarrierDocumentationStatusCalculator;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.UploadCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.CarrierDocumentationStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CarrierDocumentationStatusCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final Instant DECIDED = Instant.parse("2026-11-20T15:00:00Z");

    @Test
    void noDocuments() {
        var summary = CarrierDocumentationStatusCalculator.summarize(1L, List.of(), TODAY);

        assertThat(summary.status()).isEqualTo(CarrierDocumentationStatus.NO_DOCUMENTS);
        assertThat(summary.reviewedDocuments()).isEmpty();
        assertThat(summary.lastReviewedAt()).isNull();
    }

    @Test
    void allApprovedAndValidIsReviewed() {
        var summary = CarrierDocumentationStatusCalculator.summarize(1L,
                List.of(license(1, "2030-01-01", ReviewDecisionType.APPROVED)), TODAY);

        assertThat(summary.status()).isEqualTo(CarrierDocumentationStatus.REVIEWED);
        assertThat(summary.reviewedDocuments()).hasSize(1);
        assertThat(summary.reviewedDocuments().get(0).expiresAt()).isEqualTo(LocalDate.of(2030, 1, 1));
        assertThat(summary.lastReviewedAt()).isEqualTo(DECIDED);
    }

    @Test
    void pendingDocumentMakesItInReview() {
        var summary = CarrierDocumentationStatusCalculator.summarize(1L, List.of(
                license(1, "2030-01-01", ReviewDecisionType.APPROVED),
                soat(1, null)), TODAY);

        assertThat(summary.status()).isEqualTo(CarrierDocumentationStatus.IN_REVIEW);
        assertThat(summary.reviewedDocuments()).hasSize(1);
    }

    @Test
    void anyProblemWinsOverPending() {
        var summary = CarrierDocumentationStatusCalculator.summarize(1L, List.of(
                license(1, "2030-01-01", ReviewDecisionType.OBSERVED),
                soat(1, null)), TODAY);

        assertThat(summary.status()).isEqualTo(CarrierDocumentationStatus.WITH_OBSERVATIONS);
    }

    @Test
    void expiredApprovalCountsAsProblemAndIsNotListedAsReviewed() {
        var summary = CarrierDocumentationStatusCalculator.summarize(1L,
                List.of(license(1, "2026-11-28", ReviewDecisionType.APPROVED)), TODAY);

        assertThat(summary.status()).isEqualTo(CarrierDocumentationStatus.WITH_OBSERVATIONS);
        assertThat(summary.reviewedDocuments()).isEmpty();
    }

    @Test
    void onlyTheLatestVersionOfEachDocumentCounts() {
        var summary = CarrierDocumentationStatusCalculator.summarize(1L, List.of(
                license(1, "2030-01-01", ReviewDecisionType.REJECTED),
                license(2, "2030-01-01", ReviewDecisionType.APPROVED)), TODAY);

        assertThat(summary.status()).isEqualTo(CarrierDocumentationStatus.REVIEWED);
    }

    // ------------------------------------------------------------------ helpers

    private static CarrierDocument license(int version, String validTo, ReviewDecisionType decision) {
        var document = new CarrierDocument(new UploadCarrierDocumentCommand(1L, null, 3L, DocumentType.DRIVER_LICENSE,
                new StoredFile("licencia.pdf", "application/pdf", 10, "carriers/1/driver_license/v" + version + ".pdf", "c".repeat(64)),
                version));
        document.recordExtractionSuccess(List.of(
                new ExtractedField("licenseNumber", "Q1", 0.9),
                new ExtractedField("holderName", "Ana", 0.9),
                new ExtractedField("category", "A-I", 0.9),
                new ExtractedField("validTo", validTo, 0.9)), List.of(), ExtractionMetadata.success("fake", "v1", 1L));
        if (decision != null) {
            document.decide(9L, decision, decision == ReviewDecisionType.APPROVED ? null : "comentario", DECIDED);
        }
        return document;
    }

    private static CarrierDocument soat(int version, ReviewDecisionType decision) {
        var document = new CarrierDocument(new UploadCarrierDocumentCommand(1L, 5L, 3L, DocumentType.SOAT,
                new StoredFile("soat.pdf", "application/pdf", 10, "carriers/1/soat/v" + version + ".pdf", "d".repeat(64)),
                version));
        document.recordExtractionSuccess(List.of(new ExtractedField("validTo", "2030-01-01", 0.9)), List.of(),
                ExtractionMetadata.success("fake", "v1", 1L));
        if (decision != null) {
            document.decide(9L, decision, "comentario", DECIDED);
        }
        return document;
    }
}
