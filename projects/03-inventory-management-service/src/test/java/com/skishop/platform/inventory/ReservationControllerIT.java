package com.skishop.platform.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.domain.model.ReservationStatus;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.OutboxEventRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReservationRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = {
    "spring.jpa.hibernate.ddl-auto=validate",
    "spring.liquibase.change-log=classpath:db/changelog/db.changelog-master.yaml"
})
class ReservationControllerIT {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String REDIS_IMAGE = "redis:7.2-alpine";

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(DockerImageName.parse(POSTGRES_IMAGE))
            .withDatabaseName("inventory")
            .withUsername("inventory_user")
            .withPassword("inventory_password");

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse(REDIS_IMAGE)).withExposedPorts(6379);

    @DynamicPropertySource
    static void registerDatasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.redis.host", REDIS::getHost);
        registry.add("spring.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StockItemRepository stockItemRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private StockItemEntity stockItem;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        reservationRepository.deleteAll();
        stockItemRepository.deleteAll();

        OffsetDateTime now = OffsetDateTime.now();
        stockItem = new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "SKI-900",
                "Backcountry Ski 178",
                "WH_TEST",
                50,
                40,
                5,
                5,
                0,
                false,
                "ONLINE",
                now,
                now.minusDays(1));
        stockItemRepository.save(stockItem);
    }

    @Test
    void createReservation_persistsLedgerAndOutbox() throws Exception {
        String payload = """
                {
                  \"orderId\": \"ORD-123\",
                  \"lines\": [{
                    \"sku\": \"SKI-900\",
                    \"warehouseId\": \"WH_TEST\",
                    \"quantity\": 2
                  }]
                }
                """;

        String responseBody = mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .header("Idempotency-Key", "idem-123"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reservations[0].status").value("PENDING_CONFIRMATION"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode responseJson = objectMapper.readTree(responseBody);
        String reservationId = responseJson.at("/reservations/0/id").asText();

        ReservationEntity reservation = reservationRepository.findById(reservationId).orElseThrow();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PENDING_CONFIRMATION);
        assertThat(reservation.getReservedQuantity()).isEqualTo(2);

        StockItemEntity refreshedStock = stockItemRepository
                .findBySkuIgnoreCaseAndWarehouseIdIgnoreCase("SKI-900", "WH_TEST")
                .orElseThrow();
        assertThat(refreshedStock.getAvailableQuantity()).isEqualTo(38);
        assertThat(refreshedStock.getReservedQuantity()).isEqualTo(7);

        assertThat(outboxEventRepository.findAll())
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getEventType()).isEqualTo("Inventory.Stock.Reserved");
                    assertThat(event.getStatus().name()).isEqualTo("DISPATCHED");
                });
    }

    @Test
    void createReservation_reusesResultOnDuplicateIdempotencyKey() throws Exception {
        String payload = """
                {
                  \"orderId\": \"ORD-456\",
                  \"lines\": [{
                    \"sku\": \"SKI-900\",
                    \"warehouseId\": \"WH_TEST\",
                    \"quantity\": 1
                  }]
                }
                """;

        mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .header("Idempotency-Key", "idem-dup"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .header("Idempotency-Key", "idem-dup"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reservations[0].requestedQuantity").value(1));
    }

    @Test
    void createReservation_detectsIdempotencyConflict() throws Exception {
        String payloadOne = """
                {
                  \"orderId\": \"ORD-789\",
                  \"lines\": [{
                    \"sku\": \"SKI-900\",
                    \"warehouseId\": \"WH_TEST\",
                    \"quantity\": 1
                  }]
                }
                """;
        String payloadTwo = """
                {
                  \"orderId\": \"ORD-789\",
                  \"lines\": [{
                    \"sku\": \"SKI-900\",
                    \"warehouseId\": \"WH_TEST\",
                    \"quantity\": 2
                  }]
                }
                """;

        mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadOne)
                        .header("Idempotency-Key", "idem-conflict"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadTwo)
                        .header("Idempotency-Key", "idem-conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency conflict"));
    }

    @Test
    void confirmAndReleaseReservation_updatesLedgerAndEvents() throws Exception {
        String createPayload = """
                {
                  \"orderId\": \"ORD-321\",
                  \"lines\": [{
                    \"sku\": \"SKI-900\",
                    \"warehouseId\": \"WH_TEST\",
                    \"quantity\": 2
                  }]
                }
                """;

        String createResponse = mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload)
                        .header("Idempotency-Key", "idem-flow"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String reservationId = objectMapper.readTree(createResponse).at("/reservations/0/id").asText();

        mockMvc.perform(patch("/api/v1/inventory/reservations/{reservationId}/confirm", reservationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Payment captured"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.confirmedQuantity").value(2));

        mockMvc.perform(get("/api/v1/inventory/reservations/{reservationId}", reservationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        // Create a fresh reservation to test release
        String releaseResponse = mockMvc.perform(post("/api/v1/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload)
                        .header("Idempotency-Key", "idem-flow-release"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String releaseReservationId = objectMapper.readTree(releaseResponse).at("/reservations/0/id").asText();

        mockMvc.perform(patch("/api/v1/inventory/reservations/{reservationId}/release", releaseReservationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "quantity", 2,
                                "reason", "Customer cancelled"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.releasedQuantity").value(2));
    }
}
