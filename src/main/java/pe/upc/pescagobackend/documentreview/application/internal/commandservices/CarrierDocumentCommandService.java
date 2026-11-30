package pe.upc.pescagobackend.documentreview.application.internal.commandservices;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pe.upc.pescagobackend.carrier.infrastructure.persistence.jpa.repositories.CarrierRepository;
import pe.upc.pescagobackend.documentreview.application.internal.DocumentReviewTime;
import pe.upc.pescagobackend.documentreview.application.internal.files.DocumentContentTypeDetector;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionException;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionPort;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStoragePort;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRuleContext;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRuleContext.FieldValue;
import pe.upc.pescagobackend.documentreview.application.internal.rules.DocumentRulesEngine;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentTooLargeException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentVehicleNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.CorrectDocumentFieldsCommand;
import pe.upc.pescagobackend.documentreview.domain.model.commands.SubmitCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.commands.UploadCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
    static final String UNEXPECTED_EXTRACTION_ERROR =
            "No se pudo analizar el documento. Vuelve a subirlo más tarde.";

    private final CarrierDocumentRepository documentRepository;
    private final VehicleRepository vehicleRepository;
    private final CarrierRepository carrierRepository;
    private final DocumentStoragePort storage;
    private final DocumentExtractionPort extraction;
    private final DocumentRulesEngine rulesEngine;
    private final long maxSizeBytes;
    private final Clock clock;

    public CarrierDocumentCommandService(
            CarrierDocumentRepository documentRepository,
            VehicleRepository vehicleRepository,
            CarrierRepository carrierRepository,
            DocumentStoragePort storage,
            DocumentExtractionPort extraction,
            DocumentRulesEngine rulesEngine,
            @Value("${pescago.documents.max-size-mb:5}") int maxSizeMb
    ) {
        this.documentRepository = documentRepository;
        this.vehicleRepository = vehicleRepository;
        this.carrierRepository = carrierRepository;
        this.storage = storage;
        this.extraction = extraction;
        this.rulesEngine = rulesEngine;
        this.maxSizeBytes = (long) maxSizeMb * 1024 * 1024;
        this.clock = DocumentReviewTime.clock();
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
        var saved = documentRepository.save(document);
        supersedeOlderOpenVersions(saved, command.actorUserId());
        return saved;
    }

    /**
     * Only the newest version of a document matters for review. Older versions that were still open
     * (in review, observed or unreadable) are marked SUPERSEDED so the reviewer does not decide stale files.
     */
    private void supersedeOlderOpenVersions(CarrierDocument latest, Long actorUserId) {
        var open = latest.getVehicleId() == null
                ? documentRepository.findByCarrierIdAndDocumentTypeAndVehicleIdIsNullAndStatusIn(
                        latest.getCarrierId(), latest.getDocumentType(), CarrierDocument.OPEN_STATUSES)
                : documentRepository.findByCarrierIdAndDocumentTypeAndVehicleIdAndStatusIn(
                        latest.getCarrierId(), latest.getDocumentType(), latest.getVehicleId(), CarrierDocument.OPEN_STATUSES);
        for (var older : open) {
            if (older.getDocumentVersion() < latest.getDocumentVersion()) {
                older.supersede(latest.getDocumentVersion(), actorUserId);
                documentRepository.save(older);
            }
        }
    }

    public CarrierDocument correctFields(CorrectDocumentFieldsCommand command) {
        if (command.corrections() == null || command.corrections().isEmpty()) {
            throw new IllegalArgumentException("At least one correction is required.");
        }
        var document = documentRepository.findById(command.documentId())
                .filter(found -> found.belongsToCarrier(command.carrierId()))
                .orElseThrow(DocumentNotFoundException::new);

        // A wrong document type can only be fixed by uploading the right file, not by editing fields.
        boolean typeMatches = document.getObservations().stream()
                .noneMatch(observation -> observation.getCode() == ObservationCode.WRONG_DOCUMENT_TYPE);
        var observations = rulesEngine.evaluate(ruleContext(document, previewFields(document, command.corrections()), typeMatches));
        document.correctFields(command.actorUserId(), command.corrections(), observations);
        return documentRepository.save(document);
    }

    // ------------------------------------------------------------------ internals

    private void runExtraction(CarrierDocument document, byte[] content, String contentType) {
        long started = System.nanoTime();
        try {
            var result = extraction.extract(document.getDocumentType(), content, contentType);
            var fields = result.fields().stream()
                    .map(field -> new FieldValue(field.getFieldKey(), field.effectiveValue(), field.getConfidence(), field.isCorrected()))
                    .toList();
            var observations = rulesEngine.evaluate(ruleContext(document, fields, result.documentTypeMatches()));
            document.recordExtractionSuccess(result.fields(), observations, result.metadata());
        } catch (DocumentExtractionException failure) {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            // the reason may quote document content, so it goes to the document (visible to its owner), not to the logs
            log.warn("Document {} could not be read by engine {}.", document.getId(), failure.getEngine());
            document.recordExtractionFailure(ExtractionMetadata.failure(
                    failure.getEngine(), failure.getModel(), elapsedMs, failure.getMessage()));
        } catch (RuntimeException unexpected) {
            // An adapter bug or an unforeseen client error must not leave the document stuck in UPLOADED
            // with a 500: it is recorded as unreadable so the carrier can upload it again.
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            log.error("Document {} extraction failed unexpectedly ({}).", document.getId(), unexpected.getClass().getName());
            document.recordExtractionFailure(ExtractionMetadata.failure(
                    "unknown", null, elapsedMs, UNEXPECTED_EXTRACTION_ERROR));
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

    private DocumentRuleContext ruleContext(CarrierDocument document, List<FieldValue> fields, boolean typeMatches) {
        String vehiclePlate = document.getVehicleId() == null ? null
                : vehicleRepository.findByIdAndCarrierId(document.getVehicleId(), document.getCarrierId())
                        .map(vehicle -> vehicle.getPlate())
                        .orElse(null);
        String carrierName = carrierRepository.findById(document.getCarrierId())
                .map(carrier -> carrier.getName())
                .orElse(null);
        return new DocumentRuleContext(document.getDocumentType(), fields, vehiclePlate, carrierName, typeMatches,
                LocalDate.now(clock));
    }

    /** Fields as they will look after the corrections, so observations are computed on the final values. */
    private static List<FieldValue> previewFields(CarrierDocument document, Map<String, String> corrections) {
        var byKey = new LinkedHashMap<String, FieldValue>();
        for (var field : document.getFields()) {
            byKey.put(field.getFieldKey(),
                    new FieldValue(field.getFieldKey(), field.effectiveValue(), field.getConfidence(), field.isCorrected()));
        }
        corrections.forEach((key, value) -> {
            var existing = document.getFields().stream().filter(field -> field.getFieldKey().equals(key)).findFirst();
            if (value == null || value.isBlank()) {
                // a blank correction removes the previous correction: back to the extracted value
                existing.ifPresentOrElse(
                        field -> byKey.put(key, new FieldValue(key, field.getExtractedValue(), field.getConfidence(), false)),
                        () -> byKey.remove(key));
            } else {
                byKey.put(key, new FieldValue(key, value.trim(), existing.map(f -> f.getConfidence()).orElse(null), true));
            }
        });
        return new ArrayList<>(byKey.values());
    }
}
