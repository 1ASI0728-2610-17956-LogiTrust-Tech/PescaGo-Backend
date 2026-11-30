package pe.upc.pescagobackend.documentreview.interfaces.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.upc.pescagobackend.documentreview.application.internal.DocumentReviewTime;
import pe.upc.pescagobackend.documentreview.application.internal.commandservices.DocumentReviewCommandService;
import pe.upc.pescagobackend.documentreview.application.internal.metrics.ReviewMetrics;
import pe.upc.pescagobackend.documentreview.application.internal.queryservices.DocumentReviewQueryService;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.commands.SubmitReviewDecisionCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.PageResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.ReviewDocumentResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.ReviewQueueItemResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.SubmitReviewDecisionResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.transform.CarrierDocumentResourceFromEntityAssembler;
import pe.upc.pescagobackend.documentreview.interfaces.rest.transform.DocumentReviewResourceAssembler;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;
import pe.upc.pescagobackend.shared.infrastructure.security.AuthenticatedUser;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/** HU-08b — reviewer side. Only users with role REVIEWER. Approval is always a human action. */
@RestController
@RequestMapping(value = "/api/v2/review", produces = APPLICATION_JSON_VALUE)
@Tag(name = "Document review v2", description = "HU-08 reviewer queue, decisions and metrics")
public class DocumentReviewV2Controller {

    private final DocumentReviewQueryService queryService;
    private final DocumentReviewCommandService commandService;
    private final Clock clock = DocumentReviewTime.clock();

    public DocumentReviewV2Controller(DocumentReviewQueryService queryService, DocumentReviewCommandService commandService) {
        this.queryService = queryService;
        this.commandService = commandService;
    }

    @GetMapping("/documents")
    @Operation(summary = "Review queue (default PENDING_REVIEW), oldest first")
    public PageResource<ReviewQueueItemResource> queue(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) DocumentStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        requireReviewer(user);
        var result = queryService.queue(status, page, size);
        var names = queryService.carrierNames(result.getContent().stream().map(CarrierDocument::getCarrierId).toList());
        var plates = queryService.vehiclePlates(result.getContent().stream().map(CarrierDocument::getVehicleId).toList());
        var today = LocalDate.now(clock);
        var items = result.getContent().stream()
                .map(document -> DocumentReviewResourceAssembler.toQueueItem(document, names.get(document.getCarrierId()),
                        document.getVehicleId() == null ? null : plates.get(document.getVehicleId()), today))
                .toList();
        return new PageResource<>(items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @GetMapping("/documents/{id}")
    @Operation(summary = "Document with carrier name and registered vehicle plate, for the reviewer screen")
    public ReviewDocumentResource document(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        requireReviewer(user);
        var document = queryService.documentForReview(id);
        var carrierName = queryService.carrierNames(List.of(document.getCarrierId())).get(document.getCarrierId());
        var vehiclePlate = document.getVehicleId() == null
                ? null
                : queryService.vehiclePlates(List.of(document.getVehicleId())).get(document.getVehicleId());
        return new ReviewDocumentResource(
                CarrierDocumentResourceFromEntityAssembler.toResource(document, LocalDate.now(clock)), carrierName, vehiclePlate);
    }

    @PostMapping(value = "/documents/{id}/decision", consumes = APPLICATION_JSON_VALUE)
    @Operation(summary = "Approve, observe or reject a document (comment required to observe/reject, "
            + "and to approve with blocking observations)")
    public CarrierDocumentResource decide(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id,
            @Valid @RequestBody SubmitReviewDecisionResource resource
    ) {
        requireReviewer(user);
        var document = commandService.decide(
                new SubmitReviewDecisionCommand(id, user.getUserId(), resource.decision(), resource.comment()));
        return CarrierDocumentResourceFromEntityAssembler.toResource(document, LocalDate.now(clock));
    }

    @GetMapping("/metrics")
    @Operation(summary = "Review KPIs from the audit trail (report sections 2.6/2.7)")
    public ReviewMetrics metrics(@AuthenticationPrincipal AuthenticatedUser user,
                                 @RequestParam(defaultValue = "30") int days) {
        requireReviewer(user);
        return queryService.metrics(days);
    }

    private static void requireReviewer(AuthenticatedUser user) {
        if (user == null || user.getCanonicalRole() != Role.REVIEWER) {
            throw new AccessDeniedException("Access denied");
        }
    }
}
