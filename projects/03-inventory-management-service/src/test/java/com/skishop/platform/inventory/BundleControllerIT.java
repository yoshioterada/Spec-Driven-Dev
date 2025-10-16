package com.skishop.platform.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.infrastructure.persistence.entity.BundleEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.BundleComponentRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.BundleRepository;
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
class BundleControllerIT {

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
    private BundleRepository bundleRepository;

    @Autowired
    private BundleComponentRepository bundleComponentRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        bundleComponentRepository.deleteAll();
        bundleRepository.deleteAll();
        stockItemRepository.deleteAll();

        OffsetDateTime now = OffsetDateTime.now();
        stockItemRepository.save(new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "SKI-COMP-1",
                "Component Ski",
                "WH_BUNDLE",
                40,
                30,
                5,
                5,
                0,
                false,
                "ONLINE",
                now,
                now.minusDays(2)));
        stockItemRepository.save(new StockItemEntity(
                UlidCreator.getUlid().toString(),
                "BIND-COMP-1",
                "Binding",
                "WH_BUNDLE",
                24,
                24,
                0,
                5,
                0,
                false,
                "ONLINE",
                now,
                now.minusDays(2)));
    }

    @Test
    void manageBundleLifecycle_throughRestEndpoints() throws Exception {
        String createPayload = objectMapper.writeValueAsString(Map.of(
                "bundleSku", "KIT-ADV",
                "displayName", "Advanced Kit",
                "components", java.util.List.of(
                        Map.of("componentSku", "SKI-COMP-1", "quantity", 2),
                        Map.of("componentSku", "BIND-COMP-1", "quantity", 1))));

        mockMvc.perform(post("/api/v1/inventory/bundles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/inventory/bundles/KIT-ADV/availability"));

        assertThat(bundleRepository.findByBundleSkuIgnoreCase("KIT-ADV")).isPresent();
        assertThat(bundleComponentRepository.findAll()).hasSize(2);

        mockMvc.perform(get("/api/v1/inventory/bundles/{bundleSku}/availability", "KIT-ADV"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bundleSku").value("KIT-ADV"))
                .andExpect(jsonPath("$.availableBundles").value(15))
                .andExpect(jsonPath("$.components[*].componentSku", Matchers.containsInAnyOrder("SKI-COMP-1", "BIND-COMP-1")));

        mockMvc.perform(delete("/api/v1/inventory/bundles/{bundleSku}", "KIT-ADV"))
                .andExpect(status().isNoContent());

        BundleEntity bundle = bundleRepository.findByBundleSkuIgnoreCase("KIT-ADV").orElseThrow();
        assertThat(bundle.isActive()).isFalse();
    }
}
