package pe.upc.pescagobackend.documentreview.domain.model.enums;

/**
 * Lifecycle of a carrier document. EXPIRED is never persisted: it is derived from
 * APPROVED + expiresAt in {@code CarrierDocument#effectiveStatus}. SUPERSEDED marks an open version that the
 * carrier replaced by uploading a newer one: it leaves the review queue and can no longer be decided.
 */
public enum DocumentStatus {
    UPLOADED,
    ILLEGIBLE,
    PENDING_REVIEW,
    OBSERVED,
    APPROVED,
    REJECTED,
    SUPERSEDED,
    EXPIRED
}
