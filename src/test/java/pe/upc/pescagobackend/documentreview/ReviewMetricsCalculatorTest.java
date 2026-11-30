package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.documentreview.application.internal.metrics.ReviewMetricsCalculator;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewMetricsCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    @Test
    void emptyTrailHasNoRates() {
        var metrics = ReviewMetricsCalculator.calculate(List.of(), 0, NOW, 30);

        assertThat(metrics.decisionsInWindow()).isZero();
        assertThat(metrics.approvalRate()).isNull();
        assertThat(metrics.averageHoursToFirstDecision()).isNull();
        assertThat(metrics.averageCorrectionsPerDocument()).isNull();
    }

    @Test
    void computesRatesTimesAndCorrections() {
        var events = List.of(
                // doc 1: uploaded, observed after 2h, corrected, approved
                event(1, DocumentAction.UPLOADED, "2026-11-20T10:00:00Z"),
                event(1, DocumentAction.REVIEW_OBSERVED, "2026-11-20T12:00:00Z"),
                event(1, DocumentAction.FIELDS_CORRECTED, "2026-11-20T13:00:00Z"),
                event(1, DocumentAction.REVIEW_APPROVED, "2026-11-20T14:00:00Z"),
                // doc 2: uploaded, approved after 4h
                event(2, DocumentAction.UPLOADED, "2026-11-21T08:00:00Z"),
                event(2, DocumentAction.REVIEW_APPROVED, "2026-11-21T12:00:00Z"),
                // doc 3: illegible, never decided
                event(3, DocumentAction.UPLOADED, "2026-11-22T08:00:00Z"),
                event(3, DocumentAction.EXTRACTION_FAILED, "2026-11-22T08:00:05Z"),
                // doc 4: outside the 30-day window
                event(4, DocumentAction.UPLOADED, "2026-09-01T08:00:00Z"),
                event(4, DocumentAction.REVIEW_REJECTED, "2026-09-01T09:00:00Z"));

        var metrics = ReviewMetricsCalculator.calculate(events, 5, NOW, 30);

        assertThat(metrics.pendingReview()).isEqualTo(5);
        assertThat(metrics.uploadedInWindow()).isEqualTo(3);
        assertThat(metrics.decisionsInWindow()).isEqualTo(3);
        assertThat(metrics.approvedInWindow()).isEqualTo(2);
        assertThat(metrics.observedInWindow()).isEqualTo(1);
        assertThat(metrics.rejectedInWindow()).isZero();
        assertThat(metrics.illegibleInWindow()).isEqualTo(1);
        assertThat(metrics.approvalRate()).isEqualTo(0.67);
        assertThat(metrics.averageHoursToFirstDecision()).isEqualTo(3.0); // (2h + 4h) / 2
        assertThat(metrics.averageCorrectionsPerDocument()).isEqualTo(0.33); // 1 correction / 3 docs
    }

    private static DocumentReviewEvent event(long documentId, DocumentAction action, String at) {
        return new DocumentReviewEvent(documentId, null, null, action, null, DocumentStatus.PENDING_REVIEW, null, Instant.parse(at));
    }
}
