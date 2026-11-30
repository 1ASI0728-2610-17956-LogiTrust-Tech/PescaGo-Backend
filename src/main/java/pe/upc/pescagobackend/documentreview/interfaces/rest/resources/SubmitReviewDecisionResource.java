package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;

/** Example: {"decision": "OBSERVED", "comment": "La foto del SOAT está cortada, sube la página completa."} */
public record SubmitReviewDecisionResource(@NotNull ReviewDecisionType decision, @Size(max = 1000) String comment) {
}
