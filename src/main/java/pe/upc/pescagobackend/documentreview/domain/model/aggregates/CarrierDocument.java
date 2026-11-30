package pe.upc.pescagobackend.documentreview.domain.model.aggregates;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import pe.upc.pescagobackend.documentreview.domain.exceptions.InvalidDocumentTransitionException;
import pe.upc.pescagobackend.documentreview.domain.model.commands.UploadCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;
import pe.upc.pescagobackend.documentreview.domain.model.events.CarrierDocumentStatusChangedEvent;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedFieldCorrections;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ReviewDecision;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;
import pe.upc.pescagobackend.shared.domain.model.aggregates.AuditableAbstractAggregateRoot;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HU-08 aggregate: one uploaded version of a carrier document and its review lifecycle.
 *
 * <pre>
 * UPLOADED ─► PENDING_REVIEW ─► APPROVED | OBSERVED | REJECTED   (only a REVIEWER decides)
 *         └─► ILLEGIBLE                    OBSERVED ─► (carrier corrects) ─► PENDING_REVIEW
 * </pre>
 *
 * There is deliberately no path that approves a document without a human reviewer.
 */
@Entity
@Table(name = "carrier_documents")
public class CarrierDocument extends AuditableAbstractAggregateRoot<CarrierDocument> {

    private static final List<DateTimeFormatter> ACCEPTED_DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/uuuu"));

    @Column(nullable = false)
    private Long carrierId;

    private Long vehicleId;

    @Column(nullable = false)
    private Long uploadedByUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private DocumentType documentType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentStatus status;

    @Column(nullable = false)
    private int documentVersion;

    @Embedded
    private StoredFile file;

    private LocalDate expiresAt;

    @Embedded
    private ExtractionMetadata extraction;

    @Embedded
    private ReviewDecision decision;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "carrier_document_fields", joinColumns = @JoinColumn(name = "document_id"))
    @OrderColumn(name = "item_index")
    private List<ExtractedField> fields = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "carrier_document_observations", joinColumns = @JoinColumn(name = "document_id"))
    @OrderColumn(name = "item_index")
    private List<DocumentObservation> observations = new ArrayList<>();

    protected CarrierDocument() {
    }

    public CarrierDocument(UploadCarrierDocumentCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("UploadCarrierDocumentCommand cannot be null.");
        }
        requirePositive(command.carrierId(), "Carrier id");
        requirePositive(command.uploadedByUserId(), "Uploader user id");
        if (command.documentType() == null) {
            throw new IllegalArgumentException("Document type is required.");
        }
        if (command.documentType().requiresVehicle()) {
            requirePositive(command.vehicleId(), "Vehicle id for " + command.documentType());
        } else if (command.vehicleId() != null) {
            throw new IllegalArgumentException(command.documentType() + " must not be linked to a vehicle.");
        }
        if (command.file() == null) {
            throw new IllegalArgumentException("Stored file is required.");
        }
        if (command.documentVersion() < 1) {
            throw new IllegalArgumentException("Document version must start at 1.");
        }
        this.carrierId = command.carrierId();
        this.vehicleId = command.vehicleId();
        this.uploadedByUserId = command.uploadedByUserId();
        this.documentType = command.documentType();
        this.file = command.file();
        this.documentVersion = command.documentVersion();
        this.status = DocumentStatus.UPLOADED;
        raise(DocumentAction.UPLOADED, null, command.uploadedByUserId(), Role.CARRIER,
                "version=" + documentVersion, Instant.now());
    }

    // ---------------------------------------------------------------- extraction (system)

    public void recordExtractionSuccess(List<ExtractedField> extractedFields,
                                        List<DocumentObservation> detectedObservations,
                                        ExtractionMetadata metadata) {
        requireStatus(DocumentAction.EXTRACTION_SUCCEEDED, DocumentStatus.UPLOADED);
        if (metadata == null || metadata.getExtractionError() != null) {
            throw new IllegalArgumentException("A successful extraction needs metadata without error.");
        }
        var safeFields = extractedFields == null ? List.<ExtractedField>of() : extractedFields;
        ensureKnownUniqueKeys(safeFields.stream().map(ExtractedField::getFieldKey).toList());

        var previous = this.status;
        this.fields.clear();
        this.fields.addAll(safeFields);
        replaceObservations(detectedObservations);
        this.extraction = metadata;
        this.expiresAt = readExpiryDate();
        this.status = DocumentStatus.PENDING_REVIEW;
        raise(DocumentAction.EXTRACTION_SUCCEEDED, previous, null, null,
                "fields=" + fields.size() + ", observations=" + observations.size(), Instant.now());
    }

    public void recordExtractionFailure(ExtractionMetadata metadata) {
        requireStatus(DocumentAction.EXTRACTION_FAILED, DocumentStatus.UPLOADED);
        if (metadata == null || metadata.getExtractionError() == null) {
            throw new IllegalArgumentException("A failed extraction needs metadata with an error.");
        }
        var previous = this.status;
        this.extraction = metadata;
        this.status = DocumentStatus.ILLEGIBLE;
        raise(DocumentAction.EXTRACTION_FAILED, previous, null, null, null, Instant.now());
    }

    // ---------------------------------------------------------------- carrier correction

    /**
     * The carrier fixes or completes extracted values. Observations are recalculated by the rules
     * engine (application layer) and passed in. Blank values remove a previous correction.
     */
    public void correctFields(Long actorUserId,
                              Map<String, String> corrections,
                              List<DocumentObservation> recalculatedObservations) {
        requireStatus(DocumentAction.FIELDS_CORRECTED, DocumentStatus.PENDING_REVIEW, DocumentStatus.OBSERVED);
        requirePositive(actorUserId, "Actor user id");
        if (corrections == null || corrections.isEmpty()) {
            throw new IllegalArgumentException("At least one correction is required.");
        }
        ensureKnownUniqueKeys(List.copyOf(corrections.keySet()));

        var previous = this.status;
        ExtractedFieldCorrections.apply(this.fields, corrections);
        replaceObservations(recalculatedObservations);
        this.expiresAt = readExpiryDate();
        this.status = DocumentStatus.PENDING_REVIEW;
        raise(DocumentAction.FIELDS_CORRECTED, previous, actorUserId, Role.CARRIER,
                "corrected=" + corrections.size(), Instant.now());
    }

    // ---------------------------------------------------------------- human review

    /**
     * Only a REVIEWER calls this (enforced at the REST layer). OBSERVED/REJECTED always need a comment;
     * APPROVED needs one too when blocking observations remain, so overriding the rules is justified in writing.
     */
    public void decide(Long reviewerUserId, ReviewDecisionType decisionType, String comment, Instant decidedAt) {
        if (decisionType == null) {
            throw new IllegalArgumentException("Decision type is required.");
        }
        var action = DocumentAction.fromDecision(decisionType);
        requireStatus(action, DocumentStatus.PENDING_REVIEW);
        boolean hasComment = comment != null && !comment.isBlank();
        if (decisionType.requiresComment() && !hasComment) {
            throw new IllegalArgumentException(decisionType + " requires a comment for the carrier.");
        }
        if (decisionType == ReviewDecisionType.APPROVED && hasBlockingObservations() && !hasComment) {
            throw new IllegalArgumentException("Approving with blocking observations requires a justification comment.");
        }

        var previous = this.status;
        this.decision = new ReviewDecision(reviewerUserId, decisionType, comment, decidedAt);
        this.status = decisionType.resultingStatus();
        raise(action, previous, reviewerUserId, Role.REVIEWER, null, decidedAt);
    }

    // ---------------------------------------------------------------- new version uploaded

    /** Versions still waiting for someone (carrier or reviewer). Decided versions stay as they are: they are audit history. */
    public static final Set<DocumentStatus> OPEN_STATUSES = Set.of(
            DocumentStatus.UPLOADED, DocumentStatus.ILLEGIBLE, DocumentStatus.PENDING_REVIEW, DocumentStatus.OBSERVED);

    /**
     * The carrier uploaded a newer version of this same document (same type and vehicle). This version leaves
     * the review queue, cannot be corrected or decided any more, and the audit trail says which version replaced it.
     */
    public void supersede(int replacementVersion, Long actorUserId) {
        requireStatus(DocumentAction.SUPERSEDED, OPEN_STATUSES.toArray(DocumentStatus[]::new));
        if (replacementVersion <= this.documentVersion) {
            throw new IllegalArgumentException("A document can only be superseded by a newer version.");
        }
        var previous = this.status;
        this.status = DocumentStatus.SUPERSEDED;
        raise(DocumentAction.SUPERSEDED, previous, actorUserId, Role.CARRIER,
                "replacedByVersion=" + replacementVersion, Instant.now());
    }

    // ---------------------------------------------------------------- queries

    /** APPROVED documents whose expiry date has passed are reported as EXPIRED (not persisted). */
    public DocumentStatus effectiveStatus(LocalDate today) {
        if (status == DocumentStatus.APPROVED && expiresAt != null && today != null && expiresAt.isBefore(today)) {
            return DocumentStatus.EXPIRED;
        }
        return status;
    }

    public boolean hasBlockingObservations() {
        return observations.stream().anyMatch(DocumentObservation::isBlocking);
    }

    public boolean belongsToCarrier(Long candidateCarrierId) {
        return candidateCarrierId != null && candidateCarrierId.equals(carrierId);
    }

    public Long getCarrierId() { return carrierId; }
    public Long getVehicleId() { return vehicleId; }
    public Long getUploadedByUserId() { return uploadedByUserId; }
    public DocumentType getDocumentType() { return documentType; }
    public DocumentStatus getStatus() { return status; }
    public int getDocumentVersion() { return documentVersion; }
    public StoredFile getFile() { return file; }
    public LocalDate getExpiresAt() { return expiresAt; }
    public ExtractionMetadata getExtraction() { return extraction; }
    public ReviewDecision getDecision() { return decision; }
    public List<ExtractedField> getFields() { return Collections.unmodifiableList(fields); }
    public List<DocumentObservation> getObservations() { return Collections.unmodifiableList(observations); }

    // ---------------------------------------------------------------- internals

    private void raise(DocumentAction action, DocumentStatus from, Long actorUserId, Role actorRole,
                       String detail, Instant occurredAt) {
        registerEvent(new CarrierDocumentStatusChangedEvent(
                this, action, from, this.status, actorUserId, actorRole, detail, occurredAt));
    }

    private void requireStatus(DocumentAction action, DocumentStatus... allowed) {
        for (var candidate : allowed) {
            if (candidate == this.status) {
                return;
            }
        }
        throw new InvalidDocumentTransitionException(action, this.status);
    }

    private void ensureKnownUniqueKeys(List<String> keys) {
        Set<String> seen = new HashSet<>();
        for (var key : keys) {
            if (!documentType.acceptsField(key)) {
                throw new IllegalArgumentException("Field '" + key + "' is not valid for " + documentType + ".");
            }
            if (!seen.add(key)) {
                throw new IllegalArgumentException("Field '" + key + "' is duplicated.");
            }
        }
    }

    private void replaceObservations(List<DocumentObservation> newObservations) {
        this.observations.clear();
        if (newObservations != null) {
            this.observations.addAll(newObservations);
        }
    }

    private LocalDate readExpiryDate() {
        return documentType.expiryFieldKey()
                .flatMap(key -> fields.stream().filter(f -> f.getFieldKey().equals(key)).findFirst())
                .map(ExtractedField::effectiveValue)
                .map(CarrierDocument::parseDate)
                .orElse(null);
    }

    /** Returns null for unparseable dates; the rules engine reports them as observations. */
    static LocalDate parseDate(String value) {
        if (value == null) {
            return null;
        }
        for (var format : ACCEPTED_DATE_FORMATS) {
            try {
                return LocalDate.parse(value.trim(), format);
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        return null;
    }

    private static void requirePositive(Long value, String name) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(name + " must be a positive number.");
        }
    }
}
