package pe.upc.pescagobackend.documentreview;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.upc.pescagobackend.carrier.domain.model.aggregates.Carrier;
import pe.upc.pescagobackend.carrier.infrastructure.persistence.jpa.repositories.CarrierRepository;
import pe.upc.pescagobackend.fleet.domain.model.aggregates.Vehicle;
import pe.upc.pescagobackend.fleet.domain.model.commands.RegisterVehicleCommand;
import pe.upc.pescagobackend.fleet.domain.model.enums.VehicleAvailabilityStatus;
import pe.upc.pescagobackend.fleet.domain.model.enums.VehicleType;
import pe.upc.pescagobackend.fleet.infrastructure.persistence.jpa.repositories.VehicleRepository;
import pe.upc.pescagobackend.iam.domain.model.aggregates.User;
import pe.upc.pescagobackend.iam.infrastructure.persistence.jpa.repositories.UserRepository;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared fixtures for HU-08 integration tests. */
final class DocumentTestSupport {

    static final byte[] PDF_BYTES = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes();
    static final byte[] PNG_BYTES = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    static final byte[] EXE_BYTES = {0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0x00};

    private static final java.util.concurrent.atomic.AtomicInteger PLATE_SEQUENCE = new java.util.concurrent.atomic.AtomicInteger();

    record CarrierAccount(String token, Long userId, Long carrierId) {
    }

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final UserRepository userRepository;
    private final CarrierRepository carrierRepository;
    private final VehicleRepository vehicleRepository;
    private final PasswordEncoder passwordEncoder;

    DocumentTestSupport(MockMvc mockMvc, ObjectMapper objectMapper, UserRepository userRepository,
                        CarrierRepository carrierRepository, VehicleRepository vehicleRepository,
                        PasswordEncoder passwordEncoder) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.userRepository = userRepository;
        this.carrierRepository = carrierRepository;
        this.vehicleRepository = vehicleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    CarrierAccount newCarrier() throws Exception {
        var email = "carrier-" + UUID.randomUUID() + "@docs.test";
        var user = saveUser(email, "carrier");
        var carrier = new Carrier();
        carrier.setUserId(user.getId());
        carrier.setName("Transportes Test");
        carrier.setDescription("HU-08 test carrier");
        carrier = carrierRepository.save(carrier);
        return new CarrierAccount(login(email), user.getId(), carrier.getId());
    }

    String newUserToken(String role) throws Exception {
        var email = role + "-" + UUID.randomUUID() + "@docs.test";
        saveUser(email, role);
        return login(email);
    }

    Long newVehicle(Long carrierId) {
        // Peruvian format (ABC-123) so plate-format rules do not add noise; a counter keeps plates unique per JVM
        int n = PLATE_SEQUENCE.getAndIncrement();
        var plate = "D" + (char) ('A' + (n / 26000) % 26) + (char) ('A' + (n / 1000) % 26) + "-" + String.format("%03d", n % 1000);
        var vehicle = new Vehicle(new RegisterVehicleCommand(carrierId, plate, VehicleType.TRUCK,
                new BigDecimal("1000.00"), null, true, VehicleAvailabilityStatus.AVAILABLE));
        return vehicleRepository.save(vehicle).getId();
    }

    static MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, MediaType.APPLICATION_PDF_VALUE, PDF_BYTES);
    }

    static MockMultipartFile file(String name, String contentType, byte[] bytes) {
        return new MockMultipartFile("file", name, contentType, bytes);
    }

    static byte[] pdfOfSize(int size) {
        var bytes = new byte[size];
        Arrays.fill(bytes, (byte) ' ');
        System.arraycopy(PDF_BYTES, 0, bytes, 0, PDF_BYTES.length);
        return bytes;
    }

    private User saveUser(String email, String role) {
        var user = new User();
        user.setUsername(email);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("secret123"));
        user.setRole(role);
        return userRepository.save(user);
    }

    private String login(String email) throws Exception {
        var response = mockMvc.perform(post("/api/v2/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"secret123\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("accessToken").asText();
    }
}
