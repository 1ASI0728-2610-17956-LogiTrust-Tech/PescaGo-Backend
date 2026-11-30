package pe.upc.pescagobackend.documentreview.interfaces.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pe.upc.pescagobackend.documentreview.application.internal.commandservices.CarrierDocumentCommandService;
import pe.upc.pescagobackend.documentreview.application.internal.queryservices.CarrierDocumentQueryService;
import pe.upc.pescagobackend.documentreview.application.internal.queryservices.DocumentReviewQueryService;
import pe.upc.pescagobackend.documentreview.domain.model.commands.CorrectDocumentFieldsCommand;
import pe.upc.pescagobackend.documentreview.domain.model.commands.SubmitCarrierDocumentCommand;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CorrectDocumentFieldsResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.DocumentReviewEventResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.DocumentTypeResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.transform.CarrierDocumentResourceFromEntityAssembler;
import pe.upc.pescagobackend.documentreview.interfaces.rest.transform.DocumentReviewResourceAssembler;
import pe.upc.pescagobackend.fleet.application.internal.services.FleetCarrierContextResolver;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;
import pe.upc.pescagobackend.shared.infrastructure.security.AuthenticatedUser;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE;

/** HU-08a — carrier side of the document review. Requires a v2 JWT (enforced by SecurityConfiguration). */
@RestController
@RequestMapping(value = "/api/v2/documents", produces = APPLICATION_JSON_VALUE)
@Tag(name = "Documents v2", description = "HU-08 carrier document upload, AI-assisted extraction and corrections")
public class CarrierDocumentV2Controller {

    private final CarrierDocumentCommandService commandService;
    private final CarrierDocumentQueryService queryService;
    private final FleetCarrierContextResolver carrierContextResolver;
    private final DocumentReviewQueryService reviewQueryService;
    private final Clock clock;

    public CarrierDocumentV2Controller(
            CarrierDocumentCommandService commandService,
            CarrierDocumentQueryService queryService,
            FleetCarrierContextResolver carrierContextResolver,
            DocumentReviewQueryService reviewQueryService
    ) {
        this.commandService = commandService;
        this.queryService = queryService;
        this.carrierContextResolver = carrierContextResolver;
        this.reviewQueryService = reviewQueryService;
        this.clock = pe.upc.pescagobackend.documentreview.application.internal.DocumentReviewTime.clock();
    }

    @GetMapping("/types")
    @Operation(summary = "List accepted document types and their required fields")
    public List<DocumentTypeResource> listTypes() {
        return Arrays.stream(DocumentType.values())
                .map(CarrierDocumentResourceFromEntityAssembler::toResource)
                .toList();
    }

    @PostMapping(consumes = MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a document (PDF, JPG or PNG up to the configured size) for review")
    public ResponseEntity<CarrierDocumentResource> upload(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("file") MultipartFile file,
            @RequestParam("documentType") DocumentType documentType,
            @RequestParam(value = "vehicleId", required = false) Long vehicleId
    ) throws IOException {
        Long carrierId = requireCarrier(user);
        var document = commandService.submit(new SubmitCarrierDocumentCommand(
                carrierId, user.getUserId(), documentType, vehicleId, file.getOriginalFilename(), file.getBytes()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toResource(document));
    }

    @GetMapping("/me")
    @Operation(summary = "List the authenticated carrier's documents (latest version per type and vehicle)")
    public List<CarrierDocumentResource> listOwn(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(defaultValue = "false") boolean includeHistory
    ) {
        Long carrierId = requireCarrier(user);
        return queryService.listForCarrier(carrierId, includeHistory).stream()
                .map(this::toResource)
                .toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a document (own document for carriers, any document for reviewers)")
    public CarrierDocumentResource getById(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        return toResource(queryService.getVisibleDocument(id, carrierScope(user)));
    }

    @GetMapping(value = "/{id}/file", produces = MediaType.ALL_VALUE)
    @Operation(summary = "Download the original file (own document for carriers, any document for reviewers)")
    public ResponseEntity<byte[]> downloadFile(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        var file = queryService.loadFile(id, carrierScope(user));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(file.filename(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Audit trail of a document (own document for carriers, any document for reviewers)")
    public List<DocumentReviewEventResource> history(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        return reviewQueryService.history(id, carrierScope(user)).stream()
                .map(DocumentReviewResourceAssembler::toResource)
                .toList();
    }

    @PutMapping(value = "/{id}/fields", consumes = APPLICATION_JSON_VALUE)
    @Operation(summary = "Correct or complete extracted fields; the document goes back to PENDING_REVIEW")
    public CarrierDocumentResource correctFields(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id,
            @Valid @RequestBody CorrectDocumentFieldsResource resource
    ) {
        Long carrierId = requireCarrier(user);
        var document = commandService.correctFields(
                new CorrectDocumentFieldsCommand(id, carrierId, user.getUserId(), resource.fields()));
        return toResource(document);
    }

    // ------------------------------------------------------------------ helpers

    private Long requireCarrier(AuthenticatedUser user) {
        if (user == null || user.getCanonicalRole() != Role.CARRIER) {
            throw new AccessDeniedException("Access denied");
        }
        return carrierContextResolver.resolveCarrierId(user)
                .orElseThrow(DocumentReviewRestExceptionHandler.CarrierProfileNotFoundException::new);
    }

    /** null = reviewer (no carrier restriction); otherwise the carrier's own id. */
    private Long carrierScope(AuthenticatedUser user) {
        if (user != null && user.getCanonicalRole() == Role.REVIEWER) {
            return null;
        }
        return requireCarrier(user);
    }

    private CarrierDocumentResource toResource(pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument document) {
        return CarrierDocumentResourceFromEntityAssembler.toResource(document, LocalDate.now(clock));
    }
}
