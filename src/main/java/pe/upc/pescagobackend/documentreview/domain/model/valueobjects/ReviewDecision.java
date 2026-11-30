package pe.upc.pescagobackend.documentreview.domain.model.valueobjects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;

import java.time.Instant;

/** Last human decision on the document. Full history lives in document_review_events. */
@Embeddable
public class ReviewDecision {

    private Long reviewerUserId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ReviewDecisionType decisionType;

    @Column(length = 1000)
    private String decisionComment;

    private Instant decidedAt;

    protected ReviewDecision() {
    }

    public ReviewDecision(Long reviewerUserId, ReviewDecisionType decisionType, String decisionComment, Instant decidedAt) {
        if (reviewerUserId == null || reviewerUserId <= 0) {
            throw new IllegalArgumentException("Reviewer user id is required.");
        }
        if (decisionType == null || decidedAt == null) {
            throw new IllegalArgumentException("Decision type and date are required.");
        }
        this.reviewerUserId = reviewerUserId;
        this.decisionType = decisionType;
        this.decisionComment = decisionComment == null || decisionComment.isBlank() ? null : decisionComment.trim();
        this.decidedAt = decidedAt;
    }

    public Long getReviewerUserId() { return reviewerUserId; }
    public ReviewDecisionType getDecisionType() { return decisionType; }
    public String getDecisionComment() { return decisionComment; }
    public Instant getDecidedAt() { return decidedAt; }
}
