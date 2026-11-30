package pe.upc.pescagobackend.documentreview.domain.model.enums;

/**
 * Lifecycle of a carrier document. EXPIRED is never persisted: it is derived from
 * APPROVED + expiresAt in {@code CarrierDocument#effectiveStatus}.
 */
public enum DocumentStatus {
    UPLOADED,
    ILLEGIBLE,
    PENDING_REVIEW,
    OBSERVED,
    APPROVED,
    REJECTED,
    EXPIRED
}
