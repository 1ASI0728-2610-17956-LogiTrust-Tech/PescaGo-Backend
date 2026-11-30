package pe.upc.pescagobackend.documentreview.domain.model.events;

import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;

import java.time.Instant;

/**
 * Raised by the aggregate on every transition and published by Spring Data on save().
 * Holds the aggregate (not its id) because the id is only assigned once the first save persists it.
 * actorUserId/actorRole are null for system actions (extraction).
 */
public record CarrierDocumentStatusChangedEvent(
        CarrierDocument document,
        DocumentAction action,
        DocumentStatus fromStatus,
        DocumentStatus toStatus,
        Long actorUserId,
        Role actorRole,
        String detail,
        Instant occurredAt
) {
}
