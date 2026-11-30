package pe.upc.pescagobackend.documentreview.domain.model.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;

import java.time.Instant;

/**
 * Append-only audit trail for HU-08 (criterion CA-6). Source for the KPIs of report sections 2.6/2.7:
 * review times, number of corrections and decisions. Never stores document content or extracted values.
 */
@Entity
@Table(name = "document_review_events")
public class DocumentReviewEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long documentId;

    /** Null for system actions (extraction). */
    private Long actorUserId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Role actorRole;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DocumentAction action;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private DocumentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentStatus toStatus;

    @Column(length = 300)
    private String detail;

    @Column(nullable = false)
    private Instant occurredAt;

    protected DocumentReviewEvent() {
    }

    public DocumentReviewEvent(Long documentId, Long actorUserId, Role actorRole, DocumentAction action,
                               DocumentStatus fromStatus, DocumentStatus toStatus, String detail, Instant occurredAt) {
        if (documentId == null || action == null || toStatus == null || occurredAt == null) {
            throw new IllegalArgumentException("documentId, action, toStatus and occurredAt are required.");
        }
        this.documentId = documentId;
        this.actorUserId = actorUserId;
        this.actorRole = actorRole;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.detail = detail;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public Long getDocumentId() { return documentId; }
    public Long getActorUserId() { return actorUserId; }
    public Role getActorRole() { return actorRole; }
    public DocumentAction getAction() { return action; }
    public DocumentStatus getFromStatus() { return fromStatus; }
    public DocumentStatus getToStatus() { return toStatus; }
    public String getDetail() { return detail; }
    public Instant getOccurredAt() { return occurredAt; }
}
