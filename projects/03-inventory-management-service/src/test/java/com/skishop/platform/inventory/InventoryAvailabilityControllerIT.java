package com.skishop.platform.inventory;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import java.time.OffsetDateTime;
import java.util.List;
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
class InventoryAvailabilityControllerIT {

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

    @BeforeEach
    void setUp() {
        stockItemRepository.deleteAll();

        OffsetDateTime now = OffsetDateTime.now();

        StockItemEntity warehouseA = new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "SKI-123",
                "All Mountain Ski 176",
                "WH_A",
                120,
                80,
                30,
                10,
                0,
                false,
                "ONLINE",
                now,
                now.minusDays(1));

        StockItemEntity warehouseB = new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "SKI-123",
                "All Mountain Ski 176",
                "WH_B",
                60,
                20,
                5,
                5,
                0,
                false,
                "ONLINE",
                now.minusHours(2),
                now.minusDays(2));

        StockItemEntity discontinued = new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "GLV-456",
                "Insulated Glove",
                "WH_A",
                40,
                0,
                20,
                5,
                0,
                true,
                "RETAIL",
                now.minusHours(3),
                now.minusDays(2));

        stockItemRepository.saveAll(List.of(warehouseA, warehouseB, discontinued));
    }

    @Test
    void getStockSummary_returnsAggregatedWarehouseData() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/stock-items/{sku}", "SKI-123").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("SKI-123"))
                .andExpect(jsonPath("$.totalAvailable").value(100))
                .andExpect(jsonPath("$.totalReserved").value(35))
                .andExpect(jsonPath("$.warehouses").isArray())
                .andExpect(jsonPath("$.warehouses[0].warehouseId").exists());
    }

    @Test
    void getStockSummary_returnsNotFoundForMissingSku() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/stock-items/{sku}", "UNKNOWN").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Stock item not found"));
    }

    @Test
    void getAvailability_returnsFilteredResults() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/availability")
                        .param("sku", "SKI-123")
                        .param("page", "0")
                        .param("size", "10")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].sku").value("SKI-123"))
                .andExpect(jsonPath("$.totalElements").value(2));
    }
}
