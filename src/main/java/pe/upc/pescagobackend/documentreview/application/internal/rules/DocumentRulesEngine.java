package pe.upc.pescagobackend.documentreview.application.internal.rules;

import org.springframework.stereotype.Component;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRuleContext.FieldValue;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationSeverity;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic rules that turn extracted values into observations (design section 5).
 * They never decide: BLOCKING only means a reviewer must justify an approval in writing.
 *
 * <table>
 *   <tr><td>WRONG_DOCUMENT_TYPE</td><td>BLOCKING</td><td>the engine says the file is not the declared type</td></tr>
 *   <tr><td>MISSING_FIELD</td><td>BLOCKING</td><td>a required field is empty</td></tr>
 *   <tr><td>INVALID_DATE</td><td>BLOCKING</td><td>a date field cannot be read as yyyy-MM-dd or dd/MM/yyyy</td></tr>
 *   <tr><td>EXPIRED</td><td>BLOCKING</td><td>expiry date before today (Lima)</td></tr>
 *   <tr><td>EXPIRES_SOON</td><td>WARNING</td><td>expiry date within the next 30 days</td></tr>
 *   <tr><td>PLATE_MISMATCH</td><td>BLOCKING</td><td>plate differs from the fleet vehicle (ignoring case, spaces, hyphens)</td></tr>
 *   <tr><td>INVALID_PLATE_FORMAT</td><td>WARNING</td><td>plate is not like ABC-123 / A1B-234</td></tr>
 *   <tr><td>LOW_CONFIDENCE</td><td>WARNING</td><td>engine confidence below 0.70 on a value the carrier did not correct</td></tr>
 *   <tr><td>NAME_MISMATCH</td><td>INFO</td><td>tarjeta de propiedad owner does not resemble the carrier's registered name</td></tr>
 * </table>
 */
@Component
public class DocumentRulesEngine {

    public static final int EXPIRES_SOON_DAYS = 30;
    public static final double LOW_CONFIDENCE_THRESHOLD = 0.70;

    private static final Set<String> DATE_FIELDS = Set.of("validFrom", "validTo");
    private static final Pattern PERU_PLATE = Pattern.compile("[A-Z0-9]{3}-?[0-9]{3}");
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/uuuu"));
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    public List<DocumentObservation> evaluate(DocumentRuleContext context) {
        var observations = new ArrayList<DocumentObservation>();
        checkDocumentType(context, observations);
        checkRequiredFields(context, observations);
        checkDates(context, observations);
        checkPlate(context, observations);
        checkConfidence(context, observations);
        checkOwnerName(context, observations);
        return observations;
    }

    private void checkDocumentType(DocumentRuleContext context, List<DocumentObservation> out) {
        if (!context.documentTypeMatches()) {
            out.add(blocking(ObservationCode.WRONG_DOCUMENT_TYPE, null,
                    "El archivo no parece ser un documento de tipo " + label(context.documentType())
                            + ". Verifica que subiste el documento correcto."));
        }
    }

    private void checkRequiredFields(DocumentRuleContext context, List<DocumentObservation> out) {
        for (var key : context.documentType().requiredFieldKeys()) {
            if (context.value(key).isEmpty()) {
                out.add(blocking(ObservationCode.MISSING_FIELD, key, "Falta el campo obligatorio '" + key + "'."));
            }
        }
    }

    private void checkDates(DocumentRuleContext context, List<DocumentObservation> out) {
        for (var key : DATE_FIELDS) {
            if (!context.documentType().acceptsField(key)) {
                continue;
            }
            var raw = context.value(key);
            if (raw.isEmpty()) {
                continue; // already reported as MISSING_FIELD
            }
            var date = parseDate(raw.get());
            if (date.isEmpty()) {
                out.add(blocking(ObservationCode.INVALID_DATE, key,
                        "La fecha '" + shorten(raw.get()) + "' no es válida. Usa el formato dd/mm/aaaa."));
                continue;
            }
            if (context.documentType().expiryFieldKey().filter(key::equals).isPresent()) {
                checkExpiry(date.get(), key, context.today(), out);
            }
        }
    }

    private void checkExpiry(LocalDate expiry, String key, LocalDate today, List<DocumentObservation> out) {
        if (expiry.isBefore(today)) {
            out.add(blocking(ObservationCode.EXPIRED, key, "El documento venció el " + DISPLAY.format(expiry) + "."));
        } else if (!expiry.isAfter(today.plusDays(EXPIRES_SOON_DAYS))) {
            out.add(new DocumentObservation(ObservationCode.EXPIRES_SOON, ObservationSeverity.WARNING, key,
                    "El documento vence pronto: " + DISPLAY.format(expiry) + "."));
        }
    }

    private void checkPlate(DocumentRuleContext context, List<DocumentObservation> out) {
        if (!context.documentType().acceptsField("plate")) {
            return;
        }
        var plate = context.value("plate");
        if (plate.isEmpty()) {
            return;
        }
        var normalized = normalizePlate(plate.get());
        if (!PERU_PLATE.matcher(plate.get().trim().toUpperCase(Locale.ROOT).replace(" ", "")).matches()) {
            out.add(new DocumentObservation(ObservationCode.INVALID_PLATE_FORMAT, ObservationSeverity.WARNING, "plate",
                    "La placa '" + shorten(plate.get()) + "' no tiene el formato esperado (por ejemplo ABC-123)."));
        }
        if (context.vehiclePlate() != null && !normalized.equals(normalizePlate(context.vehiclePlate()))) {
            out.add(blocking(ObservationCode.PLATE_MISMATCH, "plate",
                    "La placa del documento (" + shorten(plate.get()) + ") no coincide con la del vehículo registrado ("
                            + context.vehiclePlate() + ")."));
        }
    }

    private void checkConfidence(DocumentRuleContext context, List<DocumentObservation> out) {
        for (FieldValue field : context.fields()) {
            boolean hasValue = field.value() != null && !field.value().isBlank();
            if (hasValue && !field.corrected() && field.confidence() != null
                    && field.confidence() < LOW_CONFIDENCE_THRESHOLD
                    && context.documentType().acceptsField(field.key())) {
                out.add(new DocumentObservation(ObservationCode.LOW_CONFIDENCE, ObservationSeverity.WARNING, field.key(),
                        "La lectura de '" + field.key() + "' es poco segura. Revisa y corrige si es necesario."));
            }
        }
    }

    private void checkOwnerName(DocumentRuleContext context, List<DocumentObservation> out) {
        if (context.documentType() != DocumentType.VEHICLE_REGISTRATION || context.carrierName() == null
                || context.carrierName().isBlank()) {
            return;
        }
        var owner = context.value("ownerName");
        if (owner.isEmpty()) {
            return;
        }
        var ownerNorm = normalizeName(owner.get());
        var carrierNorm = normalizeName(context.carrierName());
        if (!ownerNorm.contains(carrierNorm) && !carrierNorm.contains(ownerNorm)) {
            out.add(new DocumentObservation(ObservationCode.NAME_MISMATCH, ObservationSeverity.INFO, "ownerName",
                    "El titular de la tarjeta no coincide con el nombre registrado del transportista."));
        }
    }

    // ------------------------------------------------------------------ helpers

    public static Optional<LocalDate> parseDate(String value) {
        for (var format : DATE_FORMATS) {
            try {
                return Optional.of(LocalDate.parse(value.trim(), format));
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        return Optional.empty();
    }

    static String normalizePlate(String plate) {
        return plate.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    static String normalizeName(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    private static String shorten(String value) {
        return value.length() <= 40 ? value : value.substring(0, 40) + "…";
    }

    private static DocumentObservation blocking(ObservationCode code, String fieldKey, String message) {
        return new DocumentObservation(code, ObservationSeverity.BLOCKING, fieldKey, message);
    }

    private static String label(DocumentType type) {
        return switch (type) {
            case SOAT -> "SOAT";
            case VEHICLE_REGISTRATION -> "tarjeta de propiedad";
            case DRIVER_LICENSE -> "licencia de conducir";
            case SANITARY_CERTIFICATE -> "habilitación sanitaria";
        };
    }
}
