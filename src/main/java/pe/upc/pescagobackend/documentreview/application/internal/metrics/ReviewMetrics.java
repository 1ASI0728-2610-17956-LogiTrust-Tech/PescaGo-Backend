package pe.upc.pescagobackend.documentreview.application.internal.metrics;

/**
 * KPIs for report sections 2.6/2.7, computed from the audit trail.
 *
 * @param averageHoursToFirstDecision upload → first human decision, for documents decided in the window
 * @param averageCorrectionsPerDocument FIELDS_CORRECTED events per document uploaded in the window
 */
public record ReviewMetrics(
        int windowDays,
        long pendingReview,
        long uploadedInWindow,
        long decisionsInWindow,
        long approvedInWindow,
        long observedInWindow,
        long rejectedInWindow,
        long illegibleInWindow,
        Double approvalRate,
        Double averageHoursToFirstDecision,
        Double averageCorrectionsPerDocument
) {
}
