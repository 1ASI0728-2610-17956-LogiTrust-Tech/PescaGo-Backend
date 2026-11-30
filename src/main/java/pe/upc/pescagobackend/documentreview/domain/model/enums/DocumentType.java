package pe.upc.pescagobackend.documentreview.domain.model.enums;

import java.util.List;
import java.util.Optional;

/**
 * Document types accepted by HU-08 (MVP scope 2026-20).
 * Each type declares the fields the extraction must provide, whether it must be linked
 * to a fleet vehicle and which field (if any) holds its expiry date.
 */
public enum DocumentType {

    SOAT(true, "validTo",
            List.of("plate", "policyNumber", "insurer", "validFrom", "validTo")),

    VEHICLE_REGISTRATION(true, null,
            List.of("plate", "brand", "model", "ownerName", "ownerDocument")),

    DRIVER_LICENSE(false, "validTo",
            List.of("licenseNumber", "holderName", "category", "validTo")),

    SANITARY_CERTIFICATE(true, "validTo",
            List.of("certificateNumber", "plate", "issuer", "validTo"));

    private final boolean requiresVehicle;
    private final String expiryFieldKey;
    private final List<String> requiredFieldKeys;

    DocumentType(boolean requiresVehicle, String expiryFieldKey, List<String> requiredFieldKeys) {
        this.requiresVehicle = requiresVehicle;
        this.expiryFieldKey = expiryFieldKey;
        this.requiredFieldKeys = List.copyOf(requiredFieldKeys);
    }

    public boolean requiresVehicle() {
        return requiresVehicle;
    }

    public Optional<String> expiryFieldKey() {
        return Optional.ofNullable(expiryFieldKey);
    }

    public List<String> requiredFieldKeys() {
        return requiredFieldKeys;
    }

    public boolean acceptsField(String fieldKey) {
        return fieldKey != null && requiredFieldKeys.contains(fieldKey);
    }
}
