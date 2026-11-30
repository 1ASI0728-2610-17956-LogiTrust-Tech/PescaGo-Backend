package pe.upc.pescagobackend.documentreview.domain.model.enums;

/** Actions recorded in the document_review_events audit trail. */
public enum DocumentAction {
    UPLOADED,
    EXTRACTION_SUCCEEDED,
    EXTRACTION_FAILED,
    FIELDS_CORRECTED,
    REVIEW_APPROVED,
    REVIEW_OBSERVED,
    REVIEW_REJECTED,
    SUPERSEDED;

    public static DocumentAction fromDecision(ReviewDecisionType decision) {
        return switch (decision) {
            case APPROVED -> REVIEW_APPROVED;
            case OBSERVED -> REVIEW_OBSERVED;
            case REJECTED -> REVIEW_REJECTED;
        };
    }
}
