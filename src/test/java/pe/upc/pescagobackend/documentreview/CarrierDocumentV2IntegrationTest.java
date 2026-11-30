package pe.upc.pescagobackend.documentreview;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.upc.pescagobackend.carrier.infrastructure.persistence.jpa.repositories.CarrierRepository;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.entities.DocumentReviewEvent;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.CarrierDocumentRepository;
import pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories.DocumentReviewEventRepository;
import pe.upc.pescagobackend.documentreview.infrastructure.storage.InMemoryDocumentStorageAdapter;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;
import pe.upc.pescagobackend.iam.infrastructure.persistence.jpa.repositories.UserRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.EXE_BYTES;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.PDF_BYTES;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.PNG_BYTES;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.file;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.pdf;
import static pe.upc.pescagobackend.documentreview.DocumentTestSupport.pdfOfSize;

@SpringBootTest
@AutoConfigureMockMvc
class CarrierDocumentV2IntegrationTest {

    private static final String URL = "/api/v2/documents";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private CarrierRepository carrierRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private CarrierDocumentRepository documentRepository;
    @Autowired private DocumentReviewEventRepository eventRepository;
    @Autowired private InMemoryDocumentStorageAdapter storage;

    private DocumentTestSupport support;

    @BeforeEach
    void setUp() {
        support = new DocumentTestSupport(mockMvc, objectMapper, userRepository, carrierRepository, vehicleRepository, passwordEncoder);
    }

    @Test
    void uploadWithoutJwtReturns401() throws Exception {
        mockMvc.perform(multipart(URL).file(pdf("soat.pdf")).param("documentType", "DRIVER_LICENSE"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void entrepreneurCannotUpload() throws Exception {
        var token = support.newUserToken("entrepreneur");

        mockMvc.perform(multipart(URL).file(pdf("licencia.pdf")).param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void carrierUploadsSoatAndGetsItPendingReview() throws Exception {
        var carrier = support.newCarrier();
        var vehicleId = support.newVehicle(carrier.carrierId());

        var json = mockMvc.perform(multipart(URL).file(pdf("C:\\fotos\\mi soat.pdf"))
                        .param("documentType", "SOAT")
                        .param("vehicleId", vehicleId.toString())
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.documentType").value("SOAT"))
                .andExpect(jsonPath("$.documentVersion").value(1))
                .andExpect(jsonPath("$.vehicleId").value(vehicleId))
                .andExpect(jsonPath("$.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.originalFilename").value("mi soat.pdf"))
                .andExpect(jsonPath("$.fields", hasSize(5)))
                // the fake extractor always reads plate ABC-123, so the rules flag it against the fleet plate
                .andExpect(jsonPath("$.observations", hasSize(1)))
                .andExpect(jsonPath("$.observations[0].code").value("PLATE_MISMATCH"))
                .andExpect(jsonPath("$.observations[0].severity").value("BLOCKING"))
                .andExpect(jsonPath("$.extraction.engine").value("fake"))
                .andExpect(jsonPath("$.decision").value(nullValue()))
                .andExpect(jsonPath("$.storageKey").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        Long id = objectMapper.readTree(json).get("id").asLong();
        var saved = documentRepository.findById(id).orElseThrow();
        assertThat(saved.getFile().getStorageKey()).startsWith("carriers/" + carrier.carrierId() + "/soat/");
        assertThat(storage.contains(saved.getFile().getStorageKey())).isTrue();
        assertThat(eventRepository.findByDocumentIdOrderByOccurredAtAscIdAsc(id))
                .extracting(DocumentReviewEvent::getAction)
                .containsExactly(DocumentAction.UPLOADED, DocumentAction.EXTRACTION_SUCCEEDED);
    }

    @Test
    void carrierDownloadsOwnFile() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier, pdf("licencia.pdf"));

        mockMvc.perform(get(URL + "/" + id + "/file").header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().bytes(PDF_BYTES));
    }

    @Test
    void contentTypeComesFromBytesNotFromTheClient() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(file("foto.pdf", "application/pdf", PNG_BYTES))
                        .param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/png"));
    }

    @Test
    void disguisedExecutableIsRejectedWith415() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(file("soat.pdf", "application/pdf", EXE_BYTES))
                        .param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void fileOverFiveMegabytesIsRejectedWith413() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(file("grande.pdf", "application/pdf", pdfOfSize(5 * 1024 * 1024 + 1)))
                        .param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void emptyFileIsRejectedWith400() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(file("vacio.pdf", "application/pdf", new byte[0]))
                        .param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void soatWithoutVehicleIsRejectedWith400() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(pdf("soat.pdf")).param("documentType", "SOAT")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void soatForAnotherCarriersVehicleReturns404AndStoresNothing() throws Exception {
        var carrier = support.newCarrier();
        var other = support.newCarrier();
        var otherVehicle = support.newVehicle(other.carrierId());
        long before = documentRepository.count();

        mockMvc.perform(multipart(URL).file(pdf("soat.pdf")).param("documentType", "SOAT")
                        .param("vehicleId", otherVehicle.toString())
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isNotFound());
        assertThat(documentRepository.count()).isEqualTo(before);
    }

    @Test
    void invalidDocumentTypeReturns400() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(multipart(URL).file(pdf("x.pdf")).param("documentType", "PASAPORTE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reuploadCreatesNewVersionAndListShowsOnlyLatest() throws Exception {
        var carrier = support.newCarrier();
        uploadLicense(carrier, pdf("licencia-v1.pdf"));
        Long second = uploadLicense(carrier, pdf("licencia-v2.pdf"));

        mockMvc.perform(get(URL + "/me").header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].documentVersion").value(2));

        mockMvc.perform(get(URL + "/me").param("includeHistory", "true").header("Authorization", "Bearer " + carrier.token()))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[1].status").value("SUPERSEDED"));
    }

    @Test
    void carrierCannotSeeAnotherCarriersDocument() throws Exception {
        var owner = support.newCarrier();
        var intruder = support.newCarrier();
        Long id = uploadLicense(owner, pdf("licencia.pdf"));

        mockMvc.perform(get(URL + "/" + id).header("Authorization", "Bearer " + intruder.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(URL + "/" + id + "/file").header("Authorization", "Bearer " + intruder.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"category\":\"A-I\"}}")
                        .header("Authorization", "Bearer " + intruder.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void reviewerCanReadAnyDocumentButNotListOrCorrect() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier, pdf("licencia.pdf"));
        var reviewerToken = support.newUserToken("reviewer");

        mockMvc.perform(get(URL + "/" + id).header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        mockMvc.perform(get(URL + "/" + id + "/file").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get(URL + "/me").header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"category\":\"A-I\"}}")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void carrierCorrectsAFieldAndCorrectionWins() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier, pdf("licencia.pdf"));

        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"validTo\":\"15/06/2030\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.expiresAt").value("2030-06-15"))
                .andExpect(jsonPath("$.fields[?(@.key=='validTo')].value").value("15/06/2030"))
                .andExpect(jsonPath("$.fields[?(@.key=='validTo')].corrected").value(true))
                .andExpect(jsonPath("$.fields[?(@.key=='validTo')].correctedValue").value("15/06/2030"));
    }

    @Test
    void correctingAFieldForeignToTheTypeReturns400() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier, pdf("licencia.pdf"));

        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{\"plate\":\"ABC-123\"}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void emptyCorrectionReturns400() throws Exception {
        var carrier = support.newCarrier();
        Long id = uploadLicense(carrier, pdf("licencia.pdf"));

        mockMvc.perform(put(URL + "/" + id + "/fields").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\":{}}")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void typesEndpointDescribesTheFourDocuments() throws Exception {
        var carrier = support.newCarrier();

        mockMvc.perform(get(URL + "/types").header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[?(@.type=='DRIVER_LICENSE')].requiresVehicle").value(false))
                .andExpect(jsonPath("$[?(@.type=='SOAT')].requiresVehicle").value(true));
    }

    @Test
    void carrierUserWithoutCarrierProfileGets404() throws Exception {
        var token = support.newUserToken("carrier");

        mockMvc.perform(get(URL + "/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    private Long uploadLicense(DocumentTestSupport.CarrierAccount carrier, org.springframework.mock.web.MockMultipartFile upload) throws Exception {
        var json = mockMvc.perform(multipart(URL).file(upload).param("documentType", "DRIVER_LICENSE")
                        .header("Authorization", "Bearer " + carrier.token()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }
}
