package pe.upc.pescagobackend.documentreview.domain.model.enums;

/** Summary shown to entrepreneurs in HU-02. Derived from the latest version of each document; never stored. */
public enum CarrierDocumentationStatus {
    /** Every latest document is APPROVED and not expired. */
    REVIEWED,
    /** At least one document waits for review and none has problems. */
    IN_REVIEW,
    /** At least one document is OBSERVED, REJECTED, ILLEGIBLE or EXPIRED. */
    WITH_OBSERVATIONS,
    NO_DOCUMENTS
}
