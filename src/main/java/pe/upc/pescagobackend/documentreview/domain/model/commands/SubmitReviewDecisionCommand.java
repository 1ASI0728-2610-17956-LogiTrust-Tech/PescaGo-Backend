package pe.upc.pescagobackend.documentreview.domain.model.commands;

import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;

public record SubmitReviewDecisionCommand(Long documentId, Long reviewerUserId, ReviewDecisionType decision, String comment) {
}
