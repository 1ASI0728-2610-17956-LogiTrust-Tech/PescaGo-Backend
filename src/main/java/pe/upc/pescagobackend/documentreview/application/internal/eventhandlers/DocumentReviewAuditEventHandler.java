package pe.upc.pescagobackend.documentreview.application.internal.eventhandlers;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.events.CarrierDocumentStatusChangedEvent;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.DocumentReviewEventRepository;

/**
 * Persists every CarrierDocument transition. Spring Data publishes the aggregate's events right after
 * {@code CarrierDocumentRepository.save(...)}, so the document id is already assigned here.
 */
@Component
public class DocumentReviewAuditEventHandler {

    private final DocumentReviewEventRepository eventRepository;

    public DocumentReviewAuditEventHandler(DocumentReviewEventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    @EventListener
    public void on(CarrierDocumentStatusChangedEvent event) {
        eventRepository.save(new DocumentReviewEvent(
                event.document().getId(),
                event.actorUserId(),
                event.actorRole(),
                event.action(),
                event.fromStatus(),
                event.toStatus(),
                event.detail(),
                event.occurredAt()));
    }
}
