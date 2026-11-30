package pe.upc.pescagobackend.documentreview.domain.model.valueobjects;

import java.util.List;
import java.util.Map;

/**
 * Applies carrier corrections to a list of extracted fields. Lives in the same package as
 * {@link ExtractedField} so the mutators stay package-private (only the aggregate changes fields).
 */
public final class ExtractedFieldCorrections {

    private ExtractedFieldCorrections() {
    }

    public static void apply(List<ExtractedField> fields, Map<String, String> corrections) {
        corrections.forEach((key, value) -> fields.stream()
                .filter(field -> field.getFieldKey().equals(key))
                .findFirst()
                .ifPresentOrElse(
                        field -> field.applyCorrection(value),
                        () -> {
                            if (value != null && !value.isBlank()) {
                                fields.add(ExtractedField.manual(key, value));
                            }
                        }));
    }
}
