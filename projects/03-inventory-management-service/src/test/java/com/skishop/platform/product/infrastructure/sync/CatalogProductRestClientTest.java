package com.skishop.platform.product.infrastructure.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.application.model.CatalogProductPage;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogBrand;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogCategory;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogImage;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogVariant;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CatalogProductRestClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final InventoryCatalogClientProperties properties = new InventoryCatalogClientProperties(
            "http://localhost:8083",
            "variants,images,tags,specs",
            100,
            Duration.ofSeconds(2),
            4);
    private final CircuitBreakerRegistry circuitBreakerRegistry =
            CircuitBreakerRegistry.of(CircuitBreakerConfig.ofDefaults());
    private final RetryRegistry retryRegistry = RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build());
    private final TimeLimiterRegistry timeLimiterRegistry =
            TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(2)).build());
    private final BulkheadRegistry bulkheadRegistry =
            BulkheadRegistry.of(BulkheadConfig.custom().maxConcurrentCalls(10).maxWaitDuration(Duration.ZERO).build());

    private ScheduledExecutorService scheduler;
    private RestClient restClient;
    private MockRestServiceServer server;
    private CatalogProductRestClient client;

    @BeforeEach
    void setUp() {
        scheduler = Executors.newSingleThreadScheduledExecutor();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        restClient = builder.baseUrl(properties.baseUrl()).build();
        client = new CatalogProductRestClient(
                restClient,
                properties,
                circuitBreakerRegistry.circuitBreaker("catalogProductClient"),
                retryRegistry.retry("catalogProductClient"),
                timeLimiterRegistry.timeLimiter("catalogProductClient"),
                bulkheadRegistry.bulkhead("catalogProductClient"),
                scheduler);
    }

    @AfterEach
    void tearDown() {
        scheduler.shutdownNow();
        server.verify();
    }

    @Test
    void fetchProductReturnsPayload() throws Exception {
        UUID productId = UUID.randomUUID();
        CatalogProductPayload payload = samplePayload(productId);
        String json = objectMapper.writeValueAsString(payload);

        server
                .expect(requestTo("http://localhost:8083/api/v1/catalog/products/" + productId + "?include=" + properties.include()))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        Optional<CatalogProductPayload> result = client.fetchProduct(productId);
        assertThat(result).isPresent();
        CatalogProductPayload actual = result.orElseThrow();
        assertThat(actual.productId()).isEqualTo(payload.productId());
        assertThat(actual.sku()).isEqualTo(payload.sku());
        assertThat(actual.brand().name()).isEqualTo(payload.brand().name());
        assertThat(actual.category().name()).isEqualTo(payload.category().name());
        assertThat(actual.publishStatus()).isEqualTo("PUBLISHED");
    }

    @Test
    void fetchProductReturnsEmptyWhenNotFound() {
        UUID productId = UUID.randomUUID();
        server
                .expect(requestTo("http://localhost:8083/api/v1/catalog/products/" + productId + "?include=" + properties.include()))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        Optional<CatalogProductPayload> result = client.fetchProduct(productId);
        assertThat(result).isEmpty();
    }

    @Test
    void fetchProductThrowsWhenServerError() {
        UUID productId = UUID.randomUUID();
        server
                .expect(requestTo("http://localhost:8083/api/v1/catalog/products/" + productId + "?include=" + properties.include()))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.fetchProduct(productId))
                .isInstanceOf(CatalogProductClientException.class)
                .hasMessageContaining("Failed to fetch catalog product");
    }

    @Test
    void fetchProductPageReturnsItems() throws Exception {
        UUID productId = UUID.randomUUID();
        CatalogProductPayload payload = samplePayload(productId);
        String json = objectMapper.writeValueAsString(Map.of(
                "items", List.of(payload),
                "next_cursor", "cursor-123"));

        server
                .expect(requestTo("http://localhost:8083/api/v1/catalog/products?include="
                        + properties.include()
                        + "&limit=" + properties.backfillPageSize()))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        CatalogProductPage page = client.fetchProductPage(null, properties.backfillPageSize());
        assertThat(page.products()).hasSize(1);
        assertThat(page.nextCursor()).isEqualTo("cursor-123");
    }

    private CatalogProductPayload samplePayload(UUID productId) {
        CatalogBrand brand = new CatalogBrand(
                UUID.randomUUID(),
                "Atomic",
                "",
                "US",
                null,
                null,
                true,
                true,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                1L,
                "brand-checksum");
        CatalogCategory category = new CatalogCategory(
                UUID.randomUUID(),
                "Skis",
                "",
                null,
                "skis",
                1,
                0,
                true,
                null,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                1L,
                "category-checksum");
        OffsetDateTime now = OffsetDateTime.now();
        return new CatalogProductPayload(
                productId,
                "SKU-123",
                "Redster G9",
                "High performance ski",
                "Performance ski",
                brand,
                category,
                true,
                false,
                false,
                false,
                "PUBLISHED",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                BigDecimal.valueOf(699.99),
                BigDecimal.valueOf(649.99),
                BigDecimal.valueOf(400.00),
                0L,
                0L,
                now,
                null,
                1L,
                now,
                now,
                "product-checksum",
                List.<CatalogVariant>of(),
                List.<CatalogImage>of(),
                List.of("ski"),
                Map.of("terrain", "all-mountain"));
    }
}
