package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.UploadCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationCode;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ObservationSeverity;
import pe.upc.pescagobackend.documentreview.domain.model.enums.ReviewDecisionType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.DocumentObservation;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.StoredFile;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.DocumentReviewEventRepository;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class CarrierDocumentPersistenceIntegrationTest {

    @Autowired
    private CarrierDocumentRepository documentRepository;

    @Autowired
    private DocumentReviewEventRepository eventRepository;

    @AfterEach
    void cleanUp() {
        eventRepository.deleteAll();
        documentRepository.deleteAll();
    }

    @Test
    void persistsFieldsObservationsAndDecision() {
        var saved = documentRepository.save(newSoat(1));
        saved.recordExtractionSuccess(
                List.of(new ExtractedField("plate", "ABC-123", 0.97), new ExtractedField("validTo", "2027-03-31", 0.9)),
                List.of(new DocumentObservation(ObservationCode.MISSING_FIELD, ObservationSeverity.BLOCKING,
                        "insurer", "Falta la aseguradora")),
                ExtractionMetadata.success("fake", "fake-v1", 150L));
        saved = documentRepository.save(saved);
        saved.decide(99L, ReviewDecisionType.OBSERVED, "Completar la aseguradora", Instant.parse("2026-11-29T20:00:00Z"));
        documentRepository.save(saved);

        var reloaded = documentRepository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.getStatus()).isEqualTo(DocumentStatus.OBSERVED);
        assertThat(reloaded.getExpiresAt()).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(reloaded.getFields()).extracting(ExtractedField::getFieldKey).containsExactly("plate", "validTo");
        assertThat(reloaded.getObservations()).hasSize(1);
        assertThat(reloaded.getFile().getStorageKey()).isEqualTo("carriers/1/soat-v1.pdf");
        assertThat(reloaded.getExtraction().getExtractionEngine()).isEqualTo("fake");
        assertThat(reloaded.getDecision().getDecisionComment()).isEqualTo("Completar la aseguradora");
        assertThat(reloaded.getCreatedAt()).isNotNull();
    }

    @Test
    void everyTransitionIsAudited() {
        var saved = documentRepository.save(newSoat(1));
        saved.recordExtractionSuccess(
                List.of(new ExtractedField("plate", "ABC-123", 0.97)), List.of(),
                ExtractionMetadata.success("fake", "fake-v1", 150L));
        saved = documentRepository.save(saved);
        saved.decide(99L, ReviewDecisionType.APPROVED, null, Instant.now());
        documentRepository.save(saved);

        var events = eventRepository.findByDocumentIdOrderByOccurredAtAscIdAsc(saved.getId());

        assertThat(events).extracting(DocumentReviewEvent::getAction).containsExactly(
                DocumentAction.UPLOADED, DocumentAction.EXTRACTION_SUCCEEDED, DocumentAction.REVIEW_APPROVED);
        assertThat(events.get(0).getFromStatus()).isNull();
        assertThat(events.get(0).getActorRole()).isEqualTo(Role.CARRIER);
        assertThat(events.get(1).getActorUserId()).isNull();
        assertThat(events.get(2).getActorUserId()).isEqualTo(99L);
        assertThat(events.get(2).getActorRole()).isEqualTo(Role.REVIEWER);
        assertThat(events.get(2).getToStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void findsLatestVersionPerCarrierTypeAndVehicle() {
        documentRepository.save(newSoat(1));
        documentRepository.save(newSoat(2));

        var latest = documentRepository
                .findTopByCarrierIdAndDocumentTypeAndVehicleIdOrderByDocumentVersionDesc(1L, DocumentType.SOAT, 5L);

        assertThat(latest).isPresent();
        assertThat(latest.get().getDocumentVersion()).isEqualTo(2);
    }

    private static CarrierDocument newSoat(int version) {
        var file = new StoredFile("soat.pdf", "application/pdf", 2048, "carriers/1/soat-v" + version + ".pdf", "b".repeat(64));
        return new CarrierDocument(new UploadCarrierDocumentCommand(1L, 5L, 3L, DocumentType.SOAT, file, version));
    }
}
