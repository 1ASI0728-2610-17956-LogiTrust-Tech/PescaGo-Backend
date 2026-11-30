package pe.upc.pescagobackend.documentreview.application.internal.metrics;

import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Pure function over the audit trail. Rates are null when there is nothing to divide by. */
public final class ReviewMetricsCalculator {

    private static final Set<DocumentAction> DECISIONS =
            EnumSet.of(DocumentAction.REVIEW_APPROVED, DocumentAction.REVIEW_OBSERVED, DocumentAction.REVIEW_REJECTED);

    private ReviewMetricsCalculator() {
    }

    public static ReviewMetrics calculate(Collection<DocumentReviewEvent> allEvents, long pendingReview, Instant now, int windowDays) {
        var since = now.minus(Duration.ofDays(windowDays));
        Map<Long, Instant> uploadedAt = new HashMap<>();
        Map<Long, Instant> firstDecisionAt = new HashMap<>();
        Map<Long, Integer> corrections = new HashMap<>();
        long uploaded = 0, decisions = 0, approved = 0, observed = 0, rejected = 0, illegible = 0;

        for (var event : allEvents) {
            var id = event.getDocumentId();
            var at = event.getOccurredAt();
            switch (event.getAction()) {
                case UPLOADED -> uploadedAt.putIfAbsent(id, at);
                case FIELDS_CORRECTED -> corrections.merge(id, 1, Integer::sum);
                default -> { }
            }
            if (DECISIONS.contains(event.getAction())) {
                firstDecisionAt.merge(id, at, (a, b) -> a.isBefore(b) ? a : b);
            }
            if (at.isBefore(since)) {
                continue;
            }
            switch (event.getAction()) {
                case UPLOADED -> uploaded++;
                case EXTRACTION_FAILED -> illegible++;
                case REVIEW_APPROVED -> { decisions++; approved++; }
                case REVIEW_OBSERVED -> { decisions++; observed++; }
                case REVIEW_REJECTED -> { decisions++; rejected++; }
                default -> { }
            }
        }

        double totalHours = 0;
        int timed = 0;
        for (var entry : firstDecisionAt.entrySet()) {
            var start = uploadedAt.get(entry.getKey());
            if (start != null && !entry.getValue().isBefore(since)) {
                totalHours += Duration.between(start, entry.getValue()).toMinutes() / 60.0;
                timed++;
            }
        }
        long uploadedInWindow = uploadedAt.entrySet().stream().filter(e -> !e.getValue().isBefore(since)).count();
        long correctionsOfThose = uploadedAt.entrySet().stream()
                .filter(e -> !e.getValue().isBefore(since))
                .mapToLong(e -> corrections.getOrDefault(e.getKey(), 0))
                .sum();

        return new ReviewMetrics(
                windowDays,
                pendingReview,
                uploaded,
                decisions,
                approved,
                observed,
                rejected,
                illegible,
                decisions == 0 ? null : round((double) approved / decisions),
                timed == 0 ? null : round(totalHours / timed),
                uploadedInWindow == 0 ? null : round((double) correctionsOfThose / uploadedInWindow));
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
