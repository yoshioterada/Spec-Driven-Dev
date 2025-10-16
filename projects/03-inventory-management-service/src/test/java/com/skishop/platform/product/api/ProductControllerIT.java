package com.skishop.platform.product.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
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
class ProductControllerIT {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String REDIS_IMAGE = "redis:7.2-alpine";

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> INVENTORY_DB = new PostgreSQLContainer<>(DockerImageName.parse(POSTGRES_IMAGE))
            .withDatabaseName("inventory")
            .withUsername("inventory_user")
            .withPassword("inventory_password");

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> PRODUCT_DB = new PostgreSQLContainer<>(DockerImageName.parse(POSTGRES_IMAGE))
            .withDatabaseName("product")
            .withUsername("product_user")
            .withPassword("product_password");

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse(REDIS_IMAGE)).withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", INVENTORY_DB::getJdbcUrl);
        registry.add("spring.datasource.username", INVENTORY_DB::getUsername);
        registry.add("spring.datasource.password", INVENTORY_DB::getPassword);

        registry.add("product.datasource.url", PRODUCT_DB::getJdbcUrl);
        registry.add("product.datasource.username", PRODUCT_DB::getUsername);
        registry.add("product.datasource.password", PRODUCT_DB::getPassword);

        registry.add("spring.redis.host", REDIS::getHost);
        registry.add("spring.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.redis.password", () -> "");

        registry.add("product.redis.host", REDIS::getHost);
        registry.add("product.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("product.redis.password", () -> "");

        registry.add("inventory.feature-flags.product-projection-enabled", () -> true);
        registry.add("inventory.feature-flags.product-crud-enabled", () -> true);
        registry.add("inventory.product.module.enabled", () -> true);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BrandJpaRepository brandRepository;

    @Autowired
    private CategoryJpaRepository categoryRepository;

    @Autowired
    private ProductJpaRepository productRepository;

    @Autowired
    private ProductVariantJpaRepository variantRepository;

    @Autowired
    private ProductImageJpaRepository imageRepository;

    @Autowired
    private ProductTagJpaRepository tagRepository;

    @Autowired
    private ProductAdditionalSpecJpaRepository additionalSpecRepository;

    private UUID brandId;
    private UUID categoryId;

    @BeforeEach
    void setUpReferenceData() {
        additionalSpecRepository.deleteAll();
        tagRepository.deleteAll();
        imageRepository.deleteAll();
        variantRepository.deleteAll();
        productRepository.deleteAll();
        categoryRepository.deleteAll();
        brandRepository.deleteAll();

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        BrandEntity brand = new BrandEntity();
        brand.setId(UUID.randomUUID());
        brand.setName("Summit Labs");
        brand.setActive(true);
        brand.setFeatured(true);
        brand.setSourceSystem("CATALOG");
        brand.setCatalogVersion(1L);
        brand.setCreatedAt(now);
        brand.setUpdatedAt(now);
        brandRepository.save(brand);
        brandId = brand.getId();

        CategoryEntity category = new CategoryEntity();
        category.setId(UUID.randomUUID());
        category.setName("Freeride Skis");
        category.setPath("SKIS>FREERIDE");
        category.setLevel(2);
        category.setSortOrder(0);
        category.setActive(true);
        category.setSourceSystem("CATALOG");
        category.setCatalogVersion(1L);
        category.setCreatedAt(now);
        category.setUpdatedAt(now);
        categoryRepository.save(category);
        categoryId = category.getId();
    }

    @Test
    void createAndRetrieveProductLifecycle() throws Exception {
        String payload = """
                {
                  "sku": "PRD-IT-001",
                  "name": "Integration Test Ski",
                  "description": "Backcountry ready integration verification",
                  "shortDescription": "Lightweight touring ski",
                  "brandId": "%s",
                  "categoryId": "%s",
                  "publishStatus": "PUBLISHED",
                  "active": true,
                  "featured": false,
                  "discontinued": false,
                  "shadowCopy": false,
                  "basePrice": 799.99,
                  "salePrice": 699.99,
                  "costPrice": 450.00,
                  "variants": [{
                    "variantType": "LENGTH",
                    "variantValue": "176",
                    "sku": "PRD-IT-001-176",
                    "additionalPrice": 0,
                    "defaultVariant": true,
                    "stockQuantity": 10
                  }],
                  "images": [{
                    "imageUrl": "https://cdn.skishop.dev/products/prd-it-001.jpg",
                    "altText": "Ski hero shot",
                    "imageType": "HERO",
                    "sortOrder": 1,
                    "primary": true
                  }],
                  "tags": ["integration", "ski"],
                  "additionalSpecs": {
                    "terrain": "All Mountain"
                  }
                }
                """.formatted(brandId, categoryId);

        JsonNode createResponse = objectMapper.readTree(mockMvc.perform(post("/api/v1/products")
                        .header("Idempotency-Key", "idem-product-it")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.variants[0].sku").value("PRD-IT-001-176"))
                .andReturn()
                .getResponse()
                .getContentAsByteArray());

        String productId = createResponse.get("id").asText();

        mockMvc.perform(get("/api/v1/products/{productId}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("PRD-IT-001"))
                .andExpect(jsonPath("$.brand.id").value(brandId.toString()));

        mockMvc.perform(get("/api/v1/products").param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(productId))
                .andExpect(jsonPath("$.hasNext").value(false));
    }
}
