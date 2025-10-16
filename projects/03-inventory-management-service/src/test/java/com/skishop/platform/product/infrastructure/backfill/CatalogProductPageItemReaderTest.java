package com.skishop.platform.product.infrastructure.backfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.application.model.CatalogProductPage;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogBrand;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogCategory;
import com.skishop.platform.product.infrastructure.sync.CatalogProductRestClient;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.batch.item.ExecutionContext;

class CatalogProductPageItemReaderTest {

    private final CatalogProductRestClient restClient = Mockito.mock(CatalogProductRestClient.class);
    private final InventoryCatalogClientProperties properties = new InventoryCatalogClientProperties(
            "http://localhost:8083",
            "variants,images,tags",
            2,
            Duration.ofSeconds(2),
            4);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    private CatalogProductPageItemReader reader;

    @BeforeEach
    void setUp() {
        reader = new CatalogProductPageItemReader(restClient, properties, meterRegistry);
        reader.open(new ExecutionContext());
    }

    @Test
    void readTraversesAllPages() {
        UUID productId = UUID.randomUUID();
        CatalogProductPayload payload = samplePayload(productId);
        when(restClient.fetchProductPage("", properties.backfillPageSize()))
                .thenReturn(new CatalogProductPage(List.of(payload), "cursor-1"));
        when(restClient.fetchProductPage("cursor-1", properties.backfillPageSize()))
                .thenReturn(new CatalogProductPage(List.of(payload), null));

        CatalogProductPayload first = reader.read();
        CatalogProductPayload second = reader.read();
        CatalogProductPayload third = reader.read();

        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        assertThat(third).isNull();
    }

    private CatalogProductPayload samplePayload(UUID productId) {
        OffsetDateTime now = OffsetDateTime.now();
        CatalogBrand brand = new CatalogBrand(
                UUID.randomUUID(),
                "Brand",
                null,
                null,
                null,
                null,
                true,
                true,
                now,
                now,
                1L,
                "brand-check");
        CatalogCategory category = new CatalogCategory(
                UUID.randomUUID(),
                "Category",
                null,
                null,
                "category",
                1,
                0,
                true,
                null,
                now,
                now,
                1L,
                "category-check");
        return new CatalogProductPayload(
                productId,
                "SKU-123",
                "Product",
                "desc",
                "short",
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
                BigDecimal.TEN,
                BigDecimal.TEN,
                BigDecimal.TEN,
                0L,
                0L,
                now,
                null,
                1L,
                now,
                now,
                "checksum",
                List.of(),
                List.of(),
                List.of("tag"),
                Map.of());
    }
}
