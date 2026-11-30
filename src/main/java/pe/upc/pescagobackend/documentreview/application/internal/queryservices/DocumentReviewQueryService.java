package pe.upc.pescagobackend.documentreview.application.internal.queryservices;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import pe.upc.pescagobackend.carrier.infrastructure.persistence.jpa.repositories.CarrierRepository;
import pe.upc.pescagobackend.documentreview.application.internal.DocumentReviewTime;
import pe.upc.pescagobackend.documentreview.application.internal.metrics.ReviewMetrics;
import pe.upc.pescagobackend.documentreview.application.internal.metrics.ReviewMetricsCalculator;
import pe.upc.pescagobackend.documentreview.application.internal.status.CarrierDocumentationStatusCalculator;
import pe.upc.pescagobackend.documentreview.application.internal.status.CarrierDocumentationSummary;
import pe.upc.pescagobackend.documentreview.domain.exceptions.CarrierNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.DocumentReviewEventRepository;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class DocumentReviewQueryService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_BULK_CARRIERS = 100;

    private final CarrierDocumentRepository documentRepository;
    private final DocumentReviewEventRepository eventRepository;
    private final CarrierRepository carrierRepository;
    private final CarrierDocumentQueryService documentQueryService;
    private final VehicleRepository vehicleRepository;
    private final Clock clock = DocumentReviewTime.clock();

    public DocumentReviewQueryService(
            CarrierDocumentRepository documentRepository,
            DocumentReviewEventRepository eventRepository,
            CarrierRepository carrierRepository,
            CarrierDocumentQueryService documentQueryService,
            VehicleRepository vehicleRepository
    ) {
        this.documentRepository = documentRepository;
        this.eventRepository = eventRepository;
        this.carrierRepository = carrierRepository;
        this.documentQueryService = documentQueryService;
        this.vehicleRepository = vehicleRepository;
    }

    /** Review queue: oldest first, so nobody waits forever. */
    public Page<CarrierDocument> queue(DocumentStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("page must be >= 0 and size between 1 and " + MAX_PAGE_SIZE + ".");
        }
        var effective = status == null ? DocumentStatus.PENDING_REVIEW : status;
        if (effective == DocumentStatus.EXPIRED) {
            throw new IllegalArgumentException("EXPIRED is derived; filter APPROVED documents instead.");
        }
        return documentRepository.findByStatus(effective,
                PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "createdAt").and(Sort.by("id"))));
    }

    public Map<Long, String> carrierNames(Collection<Long> carrierIds) {
        return carrierRepository.findAllById(new LinkedHashSet<>(carrierIds)).stream()
                .collect(Collectors.toMap(carrier -> carrier.getId(), carrier -> carrier.getName() == null ? "" : carrier.getName()));
    }

    /** Registered plate per vehicle id, so the reviewer can compare it with the plate read from the document. */
    public Map<Long, String> vehiclePlates(Collection<Long> vehicleIds) {
        var ids = vehicleIds.stream().filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (ids.isEmpty()) {
            return Map.of();
        }
        return vehicleRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(vehicle -> vehicle.getId(), vehicle -> vehicle.getPlate() == null ? "" : vehicle.getPlate()));
    }

    /** Reviewer detail: any document (reviewers are not scoped to a carrier). */
    public CarrierDocument documentForReview(Long documentId) {
        return documentQueryService.getVisibleDocument(documentId, null);
    }

    /** Audit trail; carrierScope == null means reviewer (any document). */
    public List<DocumentReviewEvent> history(Long documentId, Long carrierScope) {
        documentQueryService.getVisibleDocument(documentId, carrierScope);
        return eventRepository.findByDocumentIdOrderByOccurredAtAscIdAsc(documentId);
    }

    public ReviewMetrics metrics(int windowDays) {
        if (windowDays < 1 || windowDays > 365) {
            throw new IllegalArgumentException("days must be between 1 and 365.");
        }
        var events = eventRepository.findAll(Sort.by("occurredAt", "id"));
        long pending = documentRepository.countByStatus(DocumentStatus.PENDING_REVIEW);
        return ReviewMetricsCalculator.calculate(events, pending, clock.instant(), windowDays);
    }

    /** HU-02 public summary. Unknown carrier → 404. */
    public CarrierDocumentationSummary summaryFor(Long carrierId) {
        if (carrierId == null || !carrierRepository.existsById(carrierId)) {
            throw new CarrierNotFoundException();
        }
        return CarrierDocumentationStatusCalculator.summarize(
                carrierId, documentRepository.findByCarrierIdOrderByCreatedAtDesc(carrierId), LocalDate.now(clock));
    }

    /** Bulk version for the search screen (one request instead of one per carrier). Unknown ids are omitted. */
    public List<CarrierDocumentationSummary> summariesFor(Collection<Long> carrierIds) {
        var ids = new LinkedHashSet<>(carrierIds);
        if (ids.isEmpty() || ids.size() > MAX_BULK_CARRIERS) {
            throw new IllegalArgumentException("carrierIds must contain between 1 and " + MAX_BULK_CARRIERS + " ids.");
        }
        var existing = carrierRepository.findAllById(ids).stream().map(carrier -> carrier.getId()).collect(Collectors.toSet());
        var byCarrier = documentRepository.findByCarrierIdIn(existing).stream()
                .collect(Collectors.groupingBy(CarrierDocument::getCarrierId));
        var today = LocalDate.now(clock);
        return ids.stream()
                .filter(existing::contains)
                .map(id -> CarrierDocumentationStatusCalculator.summarize(id, byCarrier.getOrDefault(id, List.of()), today))
                .toList();
    }
}
