package pe.upc.pescagobackend.documentreview.domain.model.enums;

public enum ReviewDecisionType {
    APPROVED,
    OBSERVED,
    REJECTED;

    public boolean requiresComment() {
        return this != APPROVED;
    }

    public DocumentStatus resultingStatus() {
        return switch (this) {
            case APPROVED -> DocumentStatus.APPROVED;
            case OBSERVED -> DocumentStatus.OBSERVED;
            case REJECTED -> DocumentStatus.REJECTED;
        };
    }
}
