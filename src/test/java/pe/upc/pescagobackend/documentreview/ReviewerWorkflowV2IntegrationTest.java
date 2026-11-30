package pe.upc.pescagobackend.documentreview;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import pe.upc.pescagobackend.carrier.infrastructure.persistence.jpa.repositories.CarrierRepository;
import pe.upc.pescagobackend.documentreview.DocumentTestSupport.CarrierAccount;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;
import pe.upc.pescagobackend.iam.infrastructure.persistence.jpa.repositories.UserRepository;

import java.util.ArrayList;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.pdf;

/** HU-08b end to end: queue → decision → correction → audit → HU-02 status. */
@SpringBootTest
@AutoConfigureMockMvc
class ReviewerWorkflowV2IntegrationTest {

    private static final String DOCS = "/api/v2/documents";
    private static final String REVIEW = "/api/v2/review";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private CarrierRepository carrierRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private DocumentTestSupport support;
    private String reviewerToken;

    @BeforeEach
    void setUp() throws Exception {
        support = new DocumentTestSupport(mockMvc, objectMapper, userRepository, carrierRepository, vehicleRepository, passwordEncoder);
        reviewerToken = support.newUserToken("reviewer");
    }

    // ------------------------------------------------------------------ access

    @Test
    void onlyReviewersCanUseReviewEndpoints() throws Exception {
        var carrier = support.newCarrier();
        var entrepreneurToken = support.newUserToken("entrepreneur");
        Long id = uploadLicense(carrier);

        for (var token : new String[]{carrier.token(), entrepreneurToken}) {
            mockMvc.perform(get(REVIEW + "/documents").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(REVIEW + "/metrics").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            decide(token, id, "APPROVED", null).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(REVIEW + "/documents")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ queue

    @Test
    void queueShowsPendingDocumentsOldestFirstWithCarrierName() throws Exception {
        var first = support.newCarrier();
        var second = support.newCarrier();
        Long older = uploadLicense(first);
        Long newer = uploadLicense(second);

        var items = queueItems("PENDING_REVIEW");
        var ids = new ArrayList<Long>();
        items.forEach(item -> ids.add(item.get("id").asLong()));

        assertThat(ids).contains(older, newer);
        assertThat(ids.indexOf(older)).isLessThan(ids.indexOf(newer));
        var olderItem = items.get(ids.indexOf(older));
        assertThat(olderItem.get("carrierName").asText()).isEqualTo("Transportes Test");
        assertThat(olderItem.get("documentType").asText()).isEqualTo("DRIVER_LICENSE");
        assertThat(olderItem.get("extractionEngine").asText()).isEqualTo("fake");
    }

    @Test
    void reviewerSeesCarrierNameAndRegisteredPlate() throws Exception {
        var carrier = support.newCarrier();
        Long vehicleId = support.newVehicle(carrier.carrierId());
        Long id = upload(carrier, "SOAT", vehicleId);
        String plate = vehicleRepository.findById(vehicleId).orElseThrow().getPlate();

        var items = queueItems("PENDING_REVIEW");
        JsonNode item = null;
        for (var candidate : items) {
            if (candidate.get("id").asLong() == id) {
                item = candidate;
            }
        }
        assertThat(item).isNotNull();
        assertThat(item.get("vehiclePlate").asText()).isEqualTo(plate);

        mockMvc.perform(get(REVIEW + "/documents/" + id).header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.carrierName").value("Transportes Test"))
                .andExpect(jsonPath("$.vehiclePlate").value(plate))
                .andExpect(jsonPath("$.document.id").value(id))
                .andExpect(jsonPath("$.document.status").value("PENDING_REVIEW"));

        mockMvc.perform(get(REVIEW + "/documents/" + id).header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(REVIEW + "/documents/999999").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void newVersionTakesOlderOpenVersionOutOfTheQueue() throws Exception {
        var carrier = support.newCarrier();
        Long vehicleId = support.newVehicle(carrier.carrierId());
        Long approved = upload(carrier, "SOAT", vehicleId);
        // the fake extractor reads plate ABC-123, so approving needs a justification
        decide(reviewerToken, approved, "APPROVED", "Placa verificada en la tarjeta de propiedad.").andExpect(status().isOk());
        Long stale = upload(carrier, "SOAT", vehicleId);
        Long observed = upload(carrier, "SOAT", vehicleId);
        decide(reviewerToken, observed, "OBSERVED", "Sube la página completa.").andExpect(status().isOk());

        Long latest = upload(carrier, "SOAT", vehicleId);

        assertThat(queueIds("PENDING_REVIEW")).contains(latest).doesNotContain(stale, observed);
        assertThat(queueIds("OBSERVED")).doesNotContain(observed);
        assertThat(queueIds("SUPERSEDED")).contains(stale, observed);
        assertThat(queueIds("APPROVED")).contains(approved);
        decide(reviewerToken, stale, "APPROVED", null).andExpect(status().isConflict());
        mockMvc.perform(get(DOCS + "/" + observed + "/history").header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[-1:].action").value(org.hamcrest.Matchers.contains("SUPERSEDED")))
                .andExpect(jsonPath("$[-1:].detail").value(org.hamcrest.Matchers.contains("replacedByVersion=4")));
    }

    @Test
    void queueRejectsInvalidPaging() throws Exception {
        mockMvc.perform(get(REVIEW + "/documents").param("size", "500").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(REVIEW + "/documents").param("status", "EXPIRED").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ decisions

    @Test
    void reviewerApprovesAndTheDecisionIsFinal() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier);

        decide(reviewerToken, id, "APPROVED", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.decision.decision").value("APPROVED"))
                .andExpect(jsonPath("$.decision.decidedAt", notNullValue()));

        decide(reviewerToken, id, "REJECTED", "cambio de opinión").andExpect(status().isConflict());
        assertThat(queueIds("PENDING_REVIEW")).doesNotContain(id);
        assertThat(queueIds("APPROVED")).contains(id);

        mockMvc.perform(get(DOCS + "/" + id + "/history").header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].action").value("UPLOADED"))
                .andExpect(jsonPath("$[0].actorRole").value("CARRIER"))
                .andExpect(jsonPath("$[1].action").value("EXTRACTION_SUCCEEDED"))
                .andExpect(jsonPath("$[1].actorRole").value("SYSTEM"))
                .andExpect(jsonPath("$[2].action").value("REVIEW_APPROVED"))
                .andExpect(jsonPath("$[2].actorRole").value("REVIEWER"))
                .andExpect(jsonPath("$[2].toStatus").value("APPROVED"))
                .andExpect(jsonPath("$[2].actorUserId").doesNotExist());
    }

    @Test
    void observeNeedsCommentAndTheCarrierCanFixIt() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier);

        decide(reviewerToken, id, "OBSERVED", null).andExpect(status().isBadRequest());
        decide(reviewerToken, id, "OBSERVED", "La categoría no se lee bien, corrígela.")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OBSERVED"));

        mockMvc.perform(get(DOCS + "/" + id).header("Authorization", "Bearer " + carrier.token()))
                .andExpect(jsonPath("$.decision.comment").value("La categoría no se lee bien, corrígela."));

        mockMvc.perform(put(DOCS + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"category\":\"A-IIb\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
        assertThat(queueIds("PENDING_REVIEW")).contains(id);

        mockMvc.perform(get(DOCS + "/" + id + "/history").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(jsonPath("$[2].action").value("REVIEW_OBSERVED"))
                .andExpect(jsonPath("$[3].action").value("FIELDS_CORRECTED"))
                .andExpect(jsonPath("$[3].toStatus").value("PENDING_REVIEW"));
    }

    @Test
    void rejectNeedsCommentAndRejectedDocumentsCannotBeCorrected() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier);

        decide(reviewerToken, id, "REJECTED", "  ").andExpect(status().isBadRequest());
        decide(reviewerToken, id, "REJECTED", "No corresponde a una licencia vigente.")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        mockMvc.perform(put(DOCS + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"category\":\"A-I\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isConflict());
    }

    @Test
    void approvingWithBlockingObservationsRequiresJustification() throws Exception {
        var carrier = support.newCarrier();
        var vehicleId = support.newVehicle(carrier.carrierId());
        // the fake extractor reads plate ABC-123, which differs from the fleet plate → PLATE_MISMATCH (blocking)
        Long id = upload(carrier, "SOAT", vehicleId);

        decide(reviewerToken, id, "APPROVED", null).andExpect(status().isBadRequest());
        decide(reviewerToken, id, "APPROVED", "Verificado en el archivo: la placa coincide, la IA leyó mal.")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    void invalidOrMissingDecisionsAreRejected() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier);

        mockMvc.perform(post(REVIEW + "/documents/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"MAYBE\"}")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(REVIEW + "/documents/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isBadRequest());
        decide(reviewerToken, 987654321L, "APPROVED", null).andExpect(status().isNotFound());
    }

    @Test
    void historyIsPrivateToOwnerAndReviewers() throws Exception {
        var owner = support.newCarrier();
        var intruder = support.newCarrier();
        Long id = uploadLicense(owner);

        mockMvc.perform(get(DOCS + "/" + id + "/history").header("Authorization", "Bearer " + intruder.token()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ HU-02 status

    @Test
    void documentationStatusFollowsTheReviewLifecycle() throws Exception {
        var carrier = support.newCarrier();
        var url = "/api/v1/carriers/" + carrier.carrierId() + "/document-status";

        mockMvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_DOCUMENTS"))
                .andExpect(jsonPath("$.notice", notNullValue()));

        Long license = uploadLicense(carrier);
        mockMvc.perform(get(url)).andExpect(jsonPath("$.status").value("IN_REVIEW"));

        decide(reviewerToken, license, "APPROVED", null).andExpect(status().isOk());
        mockMvc.perform(get(url))
                .andExpect(jsonPath("$.status").value("REVIEWED"))
                .andExpect(jsonPath("$.reviewedDocuments", hasSize(1)))
                .andExpect(jsonPath("$.reviewedDocuments[0].documentType").value("DRIVER_LICENSE"))
                .andExpect(jsonPath("$.reviewedDocuments[0].expiresAt", notNullValue()))
                .andExpect(jsonPath("$.lastReviewedAt", notNullValue()))
                .andExpect(jsonPath("$.reviewedDocuments[0].fields").doesNotExist())
                .andExpect(jsonPath("$.reviewedDocuments[0].plate").doesNotExist());

        var vehicleId = support.newVehicle(carrier.carrierId());
        Long soat = upload(carrier, "SOAT", vehicleId);
        mockMvc.perform(get(url)).andExpect(jsonPath("$.status").value("IN_REVIEW"));

        decide(reviewerToken, soat, "OBSERVED", "La placa no coincide con tu vehículo.").andExpect(status().isOk());
        mockMvc.perform(get(url))
                .andExpect(jsonPath("$.status").value("WITH_OBSERVATIONS"))
                .andExpect(jsonPath("$.reviewedDocuments", hasSize(1)));
    }

    @Test
    void approvedButExpiredDocumentCountsAsObservation() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier);
        mockMvc.perform(put(DOCS + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"validTo\":\"2020-01-01\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(jsonPath("$.observations[0].code").value("EXPIRED"));

        decide(reviewerToken, id, "APPROVED", "Aprobado para la prueba aunque esté vencido.").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));

        mockMvc.perform(get("/api/v1/carriers/" + carrier.carrierId() + "/document-status"))
                .andExpect(jsonPath("$.status").value("WITH_OBSERVATIONS"))
                .andExpect(jsonPath("$.reviewedDocuments", hasSize(0)));
    }

    @Test
    void unknownCarrierStatusReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/carriers/987654321/document-status"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Carrier not found."));
    }

    @Test
    void bulkStatusSkipsUnknownCarriersAndLimitsTheRequest() throws Exception {
        var a = support.newCarrier();
        var b = support.newCarrier();
        uploadLicense(b);

        mockMvc.perform(get("/api/v1/carriers/document-status")
                        .param("carrierIds", a.carrierId() + "," + b.carrierId() + ",987654321"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].carrierId").value(a.carrierId()))
                .andExpect(jsonPath("$[0].status").value("NO_DOCUMENTS"))
                .andExpect(jsonPath("$[1].status").value("IN_REVIEW"));

        var tooMany = IntStream.rangeClosed(1, 101).mapToObj(String::valueOf).collect(Collectors.joining(","));
        mockMvc.perform(get("/api/v1/carriers/document-status").param("carrierIds", tooMany))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ metrics

    @Test
    void metricsAreComputedFromTheAuditTrail() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier);
        decide(reviewerToken, id, "APPROVED", null).andExpect(status().isOk());

        mockMvc.perform(get(REVIEW + "/metrics").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.windowDays").value(30))
                .andExpect(jsonPath("$.decisionsInWindow", notNullValue()))
                .andExpect(jsonPath("$.approvalRate", notNullValue()))
                .andExpect(jsonPath("$.averageHoursToFirstDecision", notNullValue()));
        mockMvc.perform(get(REVIEW + "/metrics").param("days", "0").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ helpers

    private Long uploadLicense(CarrierAccount carrier) throws Exception {
        return upload(carrier, "DRIVER_LICENSE", null);
    }

    private Long upload(CarrierAccount carrier, String type, Long vehicleId) throws Exception {
        var request = multipart(DOCS).file(pdf(type.toLowerCase() + ".pdf")).param("documentType", type)
                .header("Authorization", "Bearer " + carrier.token());
        if (vehicleId != null) {
            request.param("vehicleId", vehicleId.toString());
        }
        var json = mockMvc.perform(request).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }

    private ResultActions decide(String token, Long id, String decision, String comment) throws Exception {
        var body = comment == null
                ? "{\"decision\":\"%s\"}".formatted(decision)
                : objectMapper.writeValueAsString(java.util.Map.of("decision", decision, "comment", comment));
        return mockMvc.perform(post(REVIEW + "/documents/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content(body).header("Authorization", "Bearer " + token));
    }

    private JsonNode queueItems(String status) throws Exception {
        var json = mockMvc.perform(get(REVIEW + "/documents").param("status", status).param("size", "100")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("items");
    }

    private java.util.List<Long> queueIds(String status) throws Exception {
        var ids = new ArrayList<Long>();
        queueItems(status).forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
    }
}
