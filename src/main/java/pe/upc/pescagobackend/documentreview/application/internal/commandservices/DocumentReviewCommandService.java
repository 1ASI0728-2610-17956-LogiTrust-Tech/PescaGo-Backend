package pe.upc.pescagobackend.documentreview.application.internal.commandservices;

import org.springframework.stereotype.Service;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.SubmitReviewDecisionCommand;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;

import java.time.Instant;

/** HU-08b: the human decision. The aggregate enforces state, comments and justification rules. */
@Service
public class DocumentReviewCommandService {

    private final CarrierDocumentRepository documentRepository;

    public DocumentReviewCommandService(CarrierDocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    public CarrierDocument decide(SubmitReviewDecisionCommand command) {
        var document = documentRepository.findById(command.documentId()).orElseThrow(DocumentNotFoundException::new);
        document.decide(command.reviewerUserId(), command.decision(), command.comment(), Instant.now());
        return documentRepository.save(document);
    }
}
