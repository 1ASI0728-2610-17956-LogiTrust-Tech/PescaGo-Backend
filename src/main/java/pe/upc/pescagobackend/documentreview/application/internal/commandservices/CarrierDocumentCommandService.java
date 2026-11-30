package pe.upc.pescagobackend.documentreview.application.internal.commandservices;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pe.upc.pescagobackend.documentreview.application.internal.files.DocumentContentTypeDetector;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionException;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionPort;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStoragePort;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRulesEngine;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentTooLargeException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentVehicleNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.CorrectDocumentFieldsCommand;
import pe.upc.pescagobackend.documentreview.domain.model.commands.SubmitCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.commands.UploadCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * HU-08a use cases for the carrier: upload a document and correct extracted fields.
 *
 * <p>Deliberately not one big transaction: the file upload and the extraction call external services
 * (Supabase, the AI provider) and must not hold a database connection. Each save is its own transaction,
 * and every transition is audited through the aggregate's domain events.</p>
 */
@Service
public class CarrierDocumentCommandService {

    private static final Logger log = LoggerFactory.getLogger(CarrierDocumentCommandService.class);
    private static final int MAX_FILENAME_LENGTH = 255;

    private final CarrierDocumentRepository documentRepository;
    private final VehicleRepository vehicleRepository;
    private final DocumentStoragePort storage;
    private final DocumentExtractionPort extraction;
    private final DocumentRulesEngine rulesEngine;
    private final long maxSizeBytes;

    public CarrierDocumentCommandService(
            CarrierDocumentRepository documentRepository,
            VehicleRepository vehicleRepository,
            DocumentStoragePort storage,
            DocumentExtractionPort extraction,
            DocumentRulesEngine rulesEngine,
            @Value("${pescago.documents.max-size-mb:5}") int maxSizeMb
    ) {
        this.documentRepository = documentRepository;
        this.vehicleRepository = vehicleRepository;
        this.storage = storage;
        this.extraction = extraction;
        this.rulesEngine = rulesEngine;
        this.maxSizeBytes = (long) maxSizeMb * 1024 * 1024;
    }

    public CarrierDocument submit(SubmitCarrierDocumentCommand command) {
        var content = command.content();
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("The file is empty.");
        }
        if (content.length > maxSizeBytes) {
            throw new DocumentTooLargeException(maxSizeBytes);
        }
        if (command.documentType() == null) {
            throw new IllegalArgumentException("documentType is required.");
        }
        var contentType = DocumentContentTypeDetector.detect(content);
        ensureVehicleBelongsToCarrier(command.documentType(), command.vehicleId(), command.carrierId());

        int version = nextVersion(command.carrierId(), command.documentType(), command.vehicleId());
        var storageKey = buildStorageKey(command.carrierId(), command.documentType(), contentType);
        var storedFile = new StoredFile(
                sanitizeFilename(command.originalFilename(), contentType),
                contentType,
                content.length,
                storageKey,
                sha256(content));

        // Validate the aggregate before touching storage (wrong vehicle/type combos fail here, not after upload).
        var document = new CarrierDocument(new UploadCarrierDocumentCommand(
                command.carrierId(), command.vehicleId(), command.actorUserId(),
                command.documentType(), storedFile, version));

        storage.store(storageKey, content, contentType);
        try {
            document = documentRepository.save(document);
        } catch (RuntimeException persistenceFailure) {
            storage.delete(storageKey);
            throw persistenceFailure;
        }

        runExtraction(document, content, contentType);
        return documentRepository.save(document);
    }

    public CarrierDocument correctFields(CorrectDocumentFieldsCommand command) {
        if (command.corrections() == null || command.corrections().isEmpty()) {
            throw new IllegalArgumentException("At least one correction is required.");
        }
        var document = documentRepository.findById(command.documentId())
                .filter(found -> found.belongsToCarrier(command.carrierId()))
                .orElseThrow(DocumentNotFoundException::new);

        var observations = rulesEngine.evaluate(
                document.getDocumentType(), previewEffectiveValues(document, command.corrections()));
        document.correctFields(command.actorUserId(), command.corrections(), observations);
        return documentRepository.save(document);
    }

    // ------------------------------------------------------------------ internals

    private void runExtraction(CarrierDocument document, byte[] content, String contentType) {
        long started = System.nanoTime();
        try {
            var result = extraction.extract(document.getDocumentType(), content, contentType);
            var observations = rulesEngine.evaluate(document.getDocumentType(), effectiveValues(result.fields()));
            document.recordExtractionSuccess(result.fields(), observations, result.metadata());
        } catch (DocumentExtractionException failure) {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            log.warn("Document {} could not be read by {}: {}", document.getId(), failure.getEngine(), failure.getMessage());
            document.recordExtractionFailure(ExtractionMetadata.failure(
                    failure.getEngine(), failure.getModel(), elapsedMs, failure.getMessage()));
        }
    }

    private void ensureVehicleBelongsToCarrier(DocumentType type, Long vehicleId, Long carrierId) {
        if (!type.requiresVehicle() || vehicleId == null) {
            return; // the aggregate reports missing/forbidden vehicle ids with a clear 400
        }
        if (vehicleRepository.findByIdAndCarrierId(vehicleId, carrierId).isEmpty()) {
            throw new DocumentVehicleNotFoundException();
        }
    }

    private int nextVersion(Long carrierId, DocumentType type, Long vehicleId) {
        var latest = vehicleId == null
                ? documentRepository.findTopByCarrierIdAndDocumentTypeAndVehicleIdIsNullOrderByDocumentVersionDesc(carrierId, type)
                : documentRepository.findTopByCarrierIdAndDocumentTypeAndVehicleIdOrderByDocumentVersionDesc(carrierId, type, vehicleId);
        return latest.map(found -> found.getDocumentVersion() + 1).orElse(1);
    }

    private static String buildStorageKey(Long carrierId, DocumentType type, String contentType) {
        return "carriers/%d/%s/%s.%s".formatted(
                carrierId,
                type.name().toLowerCase(Locale.ROOT),
                UUID.randomUUID(),
                DocumentContentTypeDetector.extensionFor(contentType));
    }

    /** Keeps the name for display only; it is never used as a storage path. */
    static String sanitizeFilename(String original, String contentType) {
        var fallback = "documento." + DocumentContentTypeDetector.extensionFor(contentType);
        if (original == null || original.isBlank()) {
            return fallback;
        }
        var name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1)
                .replaceAll("[\\p{Cntrl}\"<>|*?:]", "_")
                .trim();
        if (name.isEmpty()) {
            return fallback;
        }
        return name.length() <= MAX_FILENAME_LENGTH ? name : name.substring(name.length() - MAX_FILENAME_LENGTH);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 not available", impossible);
        }
    }

    private static Map<String, String> effectiveValues(Iterable<ExtractedField> fields) {
        var values = new HashMap<String, String>();
        fields.forEach(field -> values.put(field.getFieldKey(), field.effectiveValue()));
        return values;
    }

    private static Map<String, String> previewEffectiveValues(CarrierDocument document, Map<String, String> corrections) {
        var values = new HashMap<String, String>();
        for (var field : document.getFields()) {
            values.put(field.getFieldKey(), field.getExtractedValue());
            if (field.getCorrectedValue() != null) {
                values.put(field.getFieldKey(), field.getCorrectedValue());
            }
        }
        corrections.forEach((key, value) -> {
            if (value == null || value.isBlank()) {
                // a blank correction removes the previous correction: fall back to the extracted value
                document.getFields().stream()
                        .filter(field -> field.getFieldKey().equals(key))
                        .findFirst()
                        .ifPresentOrElse(field -> values.put(key, field.getExtractedValue()), () -> values.remove(key));
            } else {
                values.put(key, value.trim());
            }
        });
        return values;
    }
}
