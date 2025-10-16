package com.skishop.platform.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.hamcrest.Matchers;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReplenishmentSuggestionEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.OutboxEventRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReplenishmentSuggestionRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockAdjustmentRepository;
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
class StockMaintenanceControllerIT {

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
    private StockAdjustmentRepository stockAdjustmentRepository;

    @Autowired
    private ReplenishmentSuggestionRepository replenishmentSuggestionRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private StockItemEntity stockItem;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        replenishmentSuggestionRepository.deleteAll();
        stockAdjustmentRepository.deleteAll();
        stockItemRepository.deleteAll();

        OffsetDateTime now = OffsetDateTime.now();
        stockItem = new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "SKI-ADJUST",
                "Adjustment Test Ski",
                "WH_MAINT",
                40,
                30,
                5,
                20,
                0,
                false,
                "ONLINE",
                now,
                now.minusDays(1));
        stockItemRepository.save(stockItem);
    }

    @Test
    void adjustStock_createsAuditAndSuggestion() throws Exception {
        String adjustmentPayload = objectMapper.writeValueAsString(Map.of(
                "sku", "SKI-ADJUST",
                "warehouseId", "WH_MAINT",
                "delta", -18,
                "adjustmentType", "ON_HAND",
                "reason", "Cycle count variance",
                "actorHash", "actor-123"));

        mockMvc.perform(post("/api/v1/inventory/stock-adjustments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentPayload)
                        .header("X-Correlation-Id", "corr-adjust-1"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", Matchers.containsString("/api/v1/inventory/stock-adjustments/")))
                .andExpect(jsonPath("$.sku").value("SKI-ADJUST"))
                .andExpect(jsonPath("$.deltaQuantity").value(-18))
                .andExpect(jsonPath("$.adjustmentType").value("ON_HAND"));

        StockItemEntity refreshed = stockItemRepository
                .findBySkuIgnoreCaseAndWarehouseIdIgnoreCase("SKI-ADJUST", "WH_MAINT")
                .orElseThrow();
        assertThat(refreshed.getAvailableQuantity()).isEqualTo(12);
        assertThat(refreshed.getTotalQuantity()).isEqualTo(22);

        assertThat(stockAdjustmentRepository.findAll())
                .hasSize(1)
                .first()
                .satisfies(entity -> {
                    assertThat(entity.getReason()).isEqualTo("Cycle count variance");
                    assertThat(entity.getActorHash()).isEqualTo("actor-123");
                });

        assertThat(outboxEventRepository.findAll())
                .hasSize(1)
                .first()
                .extracting(OutboxEventEntity::getEventType)
                .isEqualTo("Inventory.Stock.Adjusted");

        ReplenishmentSuggestionEntity suggestion = replenishmentSuggestionRepository.findAll().stream()
                .findFirst()
                .orElseThrow();
        assertThat(suggestion.getStatus().name()).isEqualTo("OPEN");
        assertThat(suggestion.getSuggestedQuantity()).isGreaterThan(0);

        mockMvc.perform(get("/api/v1/inventory/replenishment-suggestions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].status").value("OPEN"))
                .andExpect(jsonPath("$.data[0].sku").value("SKI-ADJUST"));

        String safetyStockPayload = objectMapper.writeValueAsString(Map.of(
                "warehouseId", "WH_MAINT",
                "safetyStock", 10,
                "reason", "Manual override"));

        mockMvc.perform(put("/api/v1/inventory/safety-stock/{sku}", "SKI-ADJUST")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(safetyStockPayload)
                        .header("X-Correlation-Id", "corr-safety-1"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/inventory/replenishment-suggestions")
                        .param("status", "RESOLVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].status").value("RESOLVED"));
    }
}
