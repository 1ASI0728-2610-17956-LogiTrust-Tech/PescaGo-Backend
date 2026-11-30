package pe.upc.pescagobackend.documentreview.application.internal.rules;

import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Everything the rules need, with values already resolved (carrier corrections applied).
 *
 * @param vehiclePlate plate registered in the fleet for the linked vehicle (null when the type has no vehicle)
 * @param carrierName  name registered for the carrier (used only for an informative check)
 */
public record DocumentRuleContext(
        DocumentType documentType,
        List<FieldValue> fields,
        String vehiclePlate,
        String carrierName,
        boolean documentTypeMatches,
        LocalDate today
) {
    public record FieldValue(String key, String value, Double confidence, boolean corrected) {
    }

    public DocumentRuleContext {
        fields = fields == null ? List.of() : List.copyOf(fields);
        if (documentType == null || today == null) {
            throw new IllegalArgumentException("documentType and today are required.");
        }
    }

    public Optional<FieldValue> field(String key) {
        return fields.stream().filter(field -> field.key().equals(key)).findFirst();
    }

    public Optional<String> value(String key) {
        return field(key).map(FieldValue::value).filter(value -> value != null && !value.isBlank()).map(String::trim);
    }
}
