package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import java.time.Instant;

/** Audit entry. The actor is shown by role only (no user ids). */
public record DocumentReviewEventResource(
        String action,
        String fromStatus,
        String toStatus,
        String actorRole,
        String detail,
        Instant occurredAt
) {
}
