package com.skishop.platform.product.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.support.RedisIdempotencyService;
import com.skishop.platform.product.api.dto.ProductImageRequest;
import com.skishop.platform.product.api.dto.ProductUpsertRequest;
import com.skishop.platform.product.api.dto.ProductVariantRequest;
import com.skishop.platform.product.application.model.ProductSearchResult;
import com.skishop.platform.product.application.model.ProductSummary;
import com.skishop.platform.product.application.port.in.ProductCommandInboundPort;
import com.skishop.platform.product.application.port.in.ProductQueryInboundPort;
import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.ProductImage;
import com.skishop.platform.product.domain.model.ProductVariant;
import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ProductControllerTest {

    private ObjectMapper objectMapper;

    @Mock
    private ProductCommandInboundPort productCommandInboundPort;

    @Mock
    private ProductQueryInboundPort productQueryInboundPort;

    @Mock
    private RedisIdempotencyService redisIdempotencyService;

    private ProductController productController;

    private OffsetDateTime now;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        productController = new ProductController(
                productCommandInboundPort,
                productQueryInboundPort,
                redisIdempotencyService,
                objectMapper);
        now = OffsetDateTime.parse("2025-01-01T00:00:00Z");
    }

    @Test
    void shouldSearchProducts() throws Exception {
        UUID productId = UUID.randomUUID();
        ProductSummary summary = new ProductSummary(
                productId,
                "SKU-100",
                "All-Mountain Ski",
                PublishStatus.PUBLISHED,
                true,
                false,
                BigDecimal.valueOf(899.99),
                BigDecimal.valueOf(799.99),
                now);
        ProductSearchResult result = new ProductSearchResult(List.of(summary), null, false);
        when(productQueryInboundPort.search(any())).thenReturn(result);

        var response = productController.searchProducts(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                5,
                null,
                null,
                null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = Objects.requireNonNull(response.getBody());
        assertThat(body.items()).hasSize(1);
        assertThat(body.items().getFirst().id()).isEqualTo(productId);
        assertThat(body.items().getFirst().publishStatus()).isEqualTo(PublishStatus.PUBLISHED);
        assertThat(body.hasNext()).isFalse();
    }

    @Test
    void shouldGetProductById() throws Exception {
        UUID productId = UUID.randomUUID();
        ProductAggregate aggregate = aggregate(productId);
        when(productQueryInboundPort.findById(productId)).thenReturn(Optional.of(aggregate));

                var response = productController.getProduct(productId);

                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(response.getHeaders().getETag()).isEqualTo(aggregate.eTag());
                var body = Objects.requireNonNull(response.getBody());
                assertThat(body.id()).isEqualTo(productId);
                assertThat(body.brand().name()).isEqualTo("Peak");
                assertThat(body.catalogVersion()).isEqualTo(1L);
    }

    @Test
    void shouldCreateProduct() throws Exception {
        UUID productId = UUID.randomUUID();
        ProductAggregate aggregate = aggregate(productId);
        when(productCommandInboundPort.createProduct(any(), any())).thenReturn(aggregate);
        when(redisIdempotencyService.find("abc123")).thenReturn(Optional.empty());
        when(redisIdempotencyService.hashRequest(any())).thenReturn("hash-value");
        doNothing().when(redisIdempotencyService).store(any(), any(), any(), anyInt());

        ProductUpsertRequest request = new ProductUpsertRequest(
                "SKU-777",
                "Summit Pro Carbon",
                "Ultimate all-mountain performance ski.",
                "High performance",
                aggregate.brand().id(),
                aggregate.category().id(),
                PublishStatus.PUBLISHED,
                true,
                true,
                false,
                false,
                "Carbon",
                "ALPINE",
                "ADVANCED",
                "172cm",
                "98mm",
                "1.7kg",
                "18m",
                "Medium",
                BigDecimal.valueOf(999.99),
                BigDecimal.valueOf(899.99),
                BigDecimal.valueOf(500.00),
                1L,
                now,
                null,
                List.of(new ProductVariantRequest(
                        null,
                        "SIZE",
                        "172",
                        "SKU-777-172",
                        BigDecimal.ZERO,
                        true,
                        50)),
                List.of(new ProductImageRequest(
                        null,
                        "https://cdn.ski-shop.com/products/sku-777/main.jpg",
                        "Primary angle",
                        "PRIMARY",
                        1,
                        true,
                        null)),
                List.of("all-mountain"),
                Map.of("terrain", "all"));

        var response = productController.createProduct(
                "abc123",
                null,
                null,
                null,
                request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getETag()).isEqualTo(aggregate.eTag());
        var location = Objects.requireNonNull(response.getHeaders().getLocation());
        assertThat(location.toString()).contains(productId.toString());
        var body = Objects.requireNonNull(response.getBody());
        assertThat(body.sku()).isEqualTo("SKU-777");
        assertThat(body.brand().id()).isEqualTo(aggregate.brand().id());

        ArgumentCaptor<Object> storedBody = ArgumentCaptor.forClass(Object.class);
        verify(redisIdempotencyService)
                .store(org.mockito.ArgumentMatchers.eq("abc123"), org.mockito.ArgumentMatchers.eq("hash-value"),
                        storedBody.capture(), org.mockito.ArgumentMatchers.eq(HttpStatus.CREATED.value()));
        assertThat(storedBody.getValue())
                .isInstanceOf(com.skishop.platform.product.api.dto.ProductResponse.class);
    }

    private ProductAggregate aggregate(UUID productId) {
        ProductAggregate.BrandSummary brand = new ProductAggregate.BrandSummary(UUID.randomUUID(), "Peak", true);
        ProductAggregate.CategorySummary category =
                new ProductAggregate.CategorySummary(UUID.randomUUID(), "All Mountain", "/winter/all", true, null, 2);
        ProductVariant variant = new ProductVariant(
                UUID.randomUUID(),
                productId,
                "SIZE",
                "172",
                "SKU-777-172",
                BigDecimal.ZERO,
                true,
                50,
                now,
                now);
        ProductImage image = new ProductImage(
                UUID.randomUUID(),
                productId,
                "https://cdn.ski-shop.com/products/sku-777/main.jpg",
                "Primary angle",
                "PRIMARY",
                1,
                true,
                "etag-1",
                now,
                now);

        return new ProductAggregate(
                productId,
                "SKU-777",
                "Summit Pro Carbon",
                "Ultimate all-mountain performance ski.",
                "High performance",
                brand,
                category,
                PublishStatus.PUBLISHED,
                true,
                true,
                false,
                false,
                "Carbon",
                "ALPINE",
                "ADVANCED",
                "172cm",
                "98mm",
                "1.7kg",
                "18m",
                "Medium",
                BigDecimal.valueOf(999.99),
                BigDecimal.valueOf(899.99),
                BigDecimal.valueOf(500.00),
                1L,
                100L,
                2500L,
                now,
                null,
                now,
                now,
                now,
                now,
                3,
                List.of(variant),
                List.of(image),
                List.of("all-mountain"),
                Map.of("terrain", "all"));
    }

}
