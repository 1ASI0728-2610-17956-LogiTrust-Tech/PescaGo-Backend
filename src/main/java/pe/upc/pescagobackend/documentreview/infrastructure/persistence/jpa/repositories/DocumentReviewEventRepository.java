package pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;

import java.util.List;

@Repository
public interface DocumentReviewEventRepository extends JpaRepository<DocumentReviewEvent, Long> {

    List<DocumentReviewEvent> findByDocumentIdOrderByOccurredAtAscIdAsc(Long documentId);
}
