package com.skishop.platform.product.infrastructure.backfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.model.ProductSyncResult.SyncOutcome;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.batch.item.Chunk;

class ProductCatalogItemWriterTest {

    private final ProductSyncInboundPort inboundPort = Mockito.mock(ProductSyncInboundPort.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final Clock clock = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final ProductCatalogItemWriter writer = new ProductCatalogItemWriter(inboundPort, clock, meterRegistry);

    @Test
    void writeDelegatesToSyncPort() {
        CatalogProductPayload payload = samplePayload();
        ProductSyncResult result = new ProductSyncResult(
                payload.productId(),
                payload.sku(),
                SyncOutcome.CREATED,
                OffsetDateTime.now(clock),
                OffsetDateTime.now(clock),
                payload.checksum());
        Mockito.when(inboundPort.syncProduct(any(), any())).thenReturn(result);

        writer.write(Chunk.of(payload));

        ArgumentCaptor<ProductSyncMetadata> metadataCaptor = ArgumentCaptor.forClass(ProductSyncMetadata.class);
                verify(inboundPort).syncProduct(Mockito.eq(payload), metadataCaptor.capture());
                ProductSyncMetadata metadata = metadataCaptor.getValue();
        assertThat(metadata.ingestChannel()).isEqualTo("BACKFILL");
                assertThat(metadata.sourceSystem()).isEqualTo("catalog-service");
    }

    @Test
    void writePropagatesFailures() {
        CatalogProductPayload payload = samplePayload();
        doThrow(new IllegalStateException("boom")).when(inboundPort).syncProduct(any(), any());

        assertThatThrownBy(() -> writer.write(Chunk.of(payload)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("boom");
    }

    private CatalogProductPayload samplePayload() {
        UUID productId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(clock);
        CatalogProductPayload.CatalogBrand brand = new CatalogProductPayload.CatalogBrand(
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
        CatalogProductPayload.CatalogCategory category = new CatalogProductPayload.CatalogCategory(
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
