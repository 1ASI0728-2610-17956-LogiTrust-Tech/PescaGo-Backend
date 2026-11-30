package pe.upc.pescagobackend.documentreview.application.internal.queryservices;

import org.springframework.stereotype.Service;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStoragePort;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;

import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;

@Service
public class CarrierDocumentQueryService {

    public record DocumentFile(String filename, String contentType, byte[] content) {
    }

    private record Slot(DocumentType type, Long vehicleId) {
    }

    private final CarrierDocumentRepository documentRepository;
    private final DocumentStoragePort storage;

    public CarrierDocumentQueryService(CarrierDocumentRepository documentRepository, DocumentStoragePort storage) {
        this.documentRepository = documentRepository;
        this.storage = storage;
    }

    /** Latest version per (type, vehicle) unless the full history is requested. Newest first. */
    public List<CarrierDocument> listForCarrier(Long carrierId, boolean includeHistory) {
        var newestFirst = Comparator
                .comparing(CarrierDocument::getCreatedAt, Comparator.nullsLast(Comparator.<Date>reverseOrder()))
                .thenComparing(CarrierDocument::getDocumentVersion, Comparator.reverseOrder());
        var all = documentRepository.findByCarrierIdOrderByCreatedAtDesc(carrierId);
        if (includeHistory) {
            return all.stream().sorted(newestFirst).toList();
        }
        var latestBySlot = new LinkedHashMap<Slot, CarrierDocument>();
        for (var document : all) {
            latestBySlot.merge(new Slot(document.getDocumentType(), document.getVehicleId()), document,
                    (current, candidate) -> candidate.getDocumentVersion() > current.getDocumentVersion() ? candidate : current);
        }
        return latestBySlot.values().stream().sorted(newestFirst).toList();
    }

    /** carrierId == null means a reviewer (can read any document). */
    public CarrierDocument getVisibleDocument(Long documentId, Long carrierId) {
        return documentRepository.findById(documentId)
                .filter(document -> carrierId == null || document.belongsToCarrier(carrierId))
                .orElseThrow(DocumentNotFoundException::new);
    }

    public DocumentFile loadFile(Long documentId, Long carrierId) {
        var document = getVisibleDocument(documentId, carrierId);
        var file = document.getFile();
        return new DocumentFile(file.getOriginalFilename(), file.getContentType(), storage.load(file.getStorageKey()));
    }
}
