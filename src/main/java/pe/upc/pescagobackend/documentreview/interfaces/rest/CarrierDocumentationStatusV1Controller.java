package pe.upc.pescagobackend.documentreview.interfaces.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.upc.pescagobackend.documentreview.application.internal.queryservices.DocumentReviewQueryService;
import pe.upc.pescagobackend.documentreview.interfaces.rest.resources.CarrierDocumentationStatusResource;
import pe.upc.pescagobackend.documentreview.interfaces.rest.transform.DocumentReviewResourceAssembler;

import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/**
 * HU-02 — documentary status of carriers for the entrepreneur search (v1, public like the rest of v1).
 * Returns only status, reviewed document types and dates: never files, plates or extracted values.
 */
@RestController
@RequestMapping(value = "/api/v1/carriers", produces = APPLICATION_JSON_VALUE)
@Tag(name = "Carrier documentation status", description = "HU-02 public summary of HU-08 reviews")
public class CarrierDocumentationStatusV1Controller {

    private final DocumentReviewQueryService queryService;

    public CarrierDocumentationStatusV1Controller(DocumentReviewQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/{carrierId}/document-status")
    @Operation(summary = "Documentary status of one carrier")
    public CarrierDocumentationStatusResource forCarrier(@PathVariable Long carrierId) {
        return DocumentReviewResourceAssembler.toResource(queryService.summaryFor(carrierId));
    }

    @GetMapping("/document-status")
    @Operation(summary = "Documentary status of several carriers, e.g. ?carrierIds=1,2,3 (max 100)")
    public List<CarrierDocumentationStatusResource> forCarriers(@RequestParam List<Long> carrierIds) {
        return queryService.summariesFor(carrierIds).stream()
                .map(DocumentReviewResourceAssembler::toResource)
                .toList();
    }
}
