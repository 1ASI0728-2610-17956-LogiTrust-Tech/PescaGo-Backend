package pe.upc.pescagobackend.documentreview;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.upc.pescagobackend.carrier.infrastructure.persistence.jpa.repositories.CarrierRepository;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionException;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionPort;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionResult;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractionMetadata;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.DocumentReviewEventRepository;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;
import pe.upc.pescagobackend.iam.infrastructure.persistence.jpa.repositories.UserRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.pdf;

/** CA-3 (illegible files) and CA-4 (missing fields → observation → correction) with a controlled extractor. */
@SpringBootTest
@AutoConfigureMockMvc
class CarrierDocumentExtractionScenariosIntegrationTest {

    private static final String URL = "/api/v2/documents";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private CarrierRepository carrierRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private DocumentReviewEventRepository eventRepository;

    @MockBean private DocumentExtractionPort extractionPort;

    private DocumentTestSupport support;

    @BeforeEach
    void setUp() {
        support = new DocumentTestSupport(mockMvc, objectMapper, userRepository, carrierRepository, vehicleRepository, passwordEncoder);
    }

    @Test
    void unreadableFileIsStoredAsIllegibleWithVisibleError() throws Exception {
        when(extractionPort.extract(any(), any(), any()))
                .thenThrow(new DocumentExtractionException("gemini", "test-model", "Image too blurry to read"));
        var carrier = support.newCarrier();

        var json = mockMvc.perform(multipart(URL).file(pdf("borrosa.pdf")).param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ILLEGIBLE"))
                .andExpect(jsonPath("$.extraction.engine").value("gemini"))
                .andExpect(jsonPath("$.extraction.error").value("Image too blurry to read"))
                .andExpect(jsonPath("$.fields", hasSize(0)))
                .andReturn().getResponse().getContentAsString();

        Long id = objectMapper.readTree(json).get("id").asLong();
        assertThat(eventRepository.findByDocumentIdOrderByOccurredAtAscIdAsc(id))
                .extracting(DocumentReviewEvent::getAction)
                .containsExactly(DocumentAction.UPLOADED, DocumentAction.EXTRACTION_FAILED);
    }

    @Test
    void unexpectedExtractorErrorIsRecordedAsIllegibleInsteadOfServerError() throws Exception {
        when(extractionPort.extract(any(), any(), any()))
                .thenThrow(new IllegalStateException("simulated client bug"));
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(pdf("licencia.pdf")).param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ILLEGIBLE"))
                .andExpect(jsonPath("$.extraction.engine").value("unknown"))
                .andExpect(jsonPath("$.extraction.error").value("No se pudo analizar el documento. Vuelve a subirlo más tarde."));
    }

    @Test
    void expiredSoatWithMatchingPlateOnlyReportsExpiry() throws Exception {
        var carrier = support.newCarrier();
        var vehicleId = support.newVehicle(carrier.carrierId());
        var plate = vehicleRepository.findById(vehicleId).orElseThrow().getPlate();
        when(extractionPort.extract(any(), any(), any())).thenReturn(new DocumentExtractionResult(
                List.of(
                        new ExtractedField("plate", plate.toLowerCase(), 0.97),
                        new ExtractedField("policyNumber", "POL-123", 0.95),
                        new ExtractedField("insurer", "Rimac", 0.95),
                        new ExtractedField("validFrom", "2024-01-01", 0.95),
                        new ExtractedField("validTo", "2025-01-01", 0.95)),
                ExtractionMetadata.success("gemini", "test-model", 900L)));

        mockMvc.perform(multipart(URL).file(pdf("soat.pdf")).param("documentType", "SOAT")
                        .param("vehicleId", vehicleId.toString())
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.expiresAt").value("2025-01-01"))
                .andExpect(jsonPath("$.observations", hasSize(1)))
                .andExpect(jsonPath("$.observations[0].code").value("EXPIRED"));
    }

    @Test
    void wrongDocumentTypeSurvivesFieldCorrections() throws Exception {
        when(extractionPort.extract(any(), any(), any())).thenReturn(new DocumentExtractionResult(
                List.of(
                        new ExtractedField("licenseNumber", "Q1", 0.9),
                        new ExtractedField("holderName", "Ana", 0.9),
                        new ExtractedField("category", "A-I", 0.9),
                        new ExtractedField("validTo", "2030-01-01", 0.9)),
                ExtractionMetadata.success("gemini", "test-model", 800L),
                false));
        var carrier = support.newCarrier();

        var json = mockMvc.perform(multipart(URL).file(pdf("dni.pdf")).param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.observations[0].code").value("WRONG_DOCUMENT_TYPE"))
                .andReturn().getResponse().getContentAsString();
        Long id = objectMapper.readTree(json).get("id").asLong();

        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"category\":\"A-IIa\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.observations[?(@.code=='WRONG_DOCUMENT_TYPE')]", hasSize(1)));
    }

    @Test
    void missingFieldBecomesObservationAndDisappearsAfterCorrection() throws Exception {
        when(extractionPort.extract(any(), any(), any())).thenReturn(new DocumentExtractionResult(
                List.of(
                        new ExtractedField("licenseNumber", "Q12345678", 0.95),
                        new ExtractedField("holderName", "Juan Perez", 0.93),
                        new ExtractedField("category", null, null),
                        new ExtractedField("validTo", "2029-01-31", 0.90)),
                ExtractionMetadata.success("gemini", "test-model", 1200L)));
        var carrier = support.newCarrier();

        var json = mockMvc.perform(multipart(URL).file(pdf("licencia.pdf")).param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.observations", hasSize(1)))
                .andExpect(jsonPath("$.observations[0].code").value("MISSING_FIELD"))
                .andExpect(jsonPath("$.observations[0].fieldKey").value("category"))
                .andExpect(jsonPath("$.observations[0].severity").value("BLOCKING"))
                .andReturn().getResponse().getContentAsString();
        Long id = objectMapper.readTree(json).get("id").asLong();

        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"category\":\"A-IIb\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.observations", hasSize(0)))
                .andExpect(jsonPath("$.fields[?(@.key=='category')].value").value("A-IIb"));
    }
}
