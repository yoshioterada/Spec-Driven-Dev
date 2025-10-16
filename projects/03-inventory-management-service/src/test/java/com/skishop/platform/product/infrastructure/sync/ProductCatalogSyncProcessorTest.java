package com.skishop.platform.product.infrastructure.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogBrand;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogCategory;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogImage;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogVariant;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.model.ProductSyncResult.SyncOutcome;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(MockitoExtension.class)
class ProductCatalogSyncProcessorTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Mock
    private ProductSyncInboundPort productSyncInboundPort;
    @Mock
    private CatalogProductRestClient catalogProductRestClient;

    private ProductCatalogSyncProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new ProductCatalogSyncProcessor(productSyncInboundPort, catalogProductRestClient);
    }

    @Test
    void processDelegatesToProductSyncService() throws Exception {
        UUID productId = UUID.randomUUID();
        CatalogProductPayload payload = samplePayload(productId);
        when(catalogProductRestClient.fetchProduct(productId)).thenReturn(Optional.of(payload));
        when(productSyncInboundPort.syncProduct(eq(payload), any(ProductSyncMetadata.class)))
                .thenReturn(new ProductSyncResult(
                        productId,
                        payload.sku(),
                        SyncOutcome.CREATED,
                        OffsetDateTime.now(),
                        OffsetDateTime.now(),
                        payload.checksum()));

        JsonNode eventNode = OBJECT_MAPPER.readTree("""
                {
                  "id": "event-1",
                  "type": "Catalog.Product.Published",
                  "occurred_at": "2024-10-15T10:15:30Z",
                  "producer": "catalog-service",
                  "schema_version": "1.0",
                  "correlation_id": "corr-123",
                  "trace_id": "trace-abc",
                  "data": {
                    "product_id": "%s",
                    "sku": "SKU-123"
                  }
                }
                """.formatted(productId));

        processor.process(eventNode);

        ArgumentCaptor<ProductSyncMetadata> metadataCaptor = ArgumentCaptor.forClass(ProductSyncMetadata.class);
        verify(productSyncInboundPort).syncProduct(eq(payload), metadataCaptor.capture());
        ProductSyncMetadata metadata = metadataCaptor.getValue();
        assertThat(metadata.sourceSystem()).isEqualTo("catalog-service");
        assertThat(metadata.ingestChannel()).isEqualTo("EVENT");
        assertThat(metadata.eventIdOptional()).contains("event-1");
        assertThat(metadata.traceIdOptional()).contains("trace-abc");
        assertThat(metadata.correlationIdOptional()).contains("corr-123");
    }

    @Test
    void processSkipsWhenProductIdMissing() throws Exception {
        JsonNode eventNode = OBJECT_MAPPER.readTree("""
                {
                  "type": "Catalog.Product.Published",
                  "data": {
                    "sku": "SKU-123"
                  }
                }
                """);

        processor.process(eventNode);

        verify(catalogProductRestClient, never()).fetchProduct(any());
        verify(productSyncInboundPort, never()).syncProduct(any(), any());
    }

    @Test
    void processSkipsWhenPayloadUnavailable() throws Exception {
        UUID productId = UUID.randomUUID();
        when(catalogProductRestClient.fetchProduct(productId)).thenReturn(Optional.empty());
        JsonNode eventNode = OBJECT_MAPPER.readTree("""
                {
                  "type": "Catalog.Product.Published",
                  "data": {
                    "product_id": "%s"
                  }
                }
                """.formatted(productId));

        processor.process(eventNode);

        verify(productSyncInboundPort, never()).syncProduct(any(), any());
    }

    private CatalogProductPayload samplePayload(UUID productId) {
        CatalogBrand brand = new CatalogBrand(
                UUID.randomUUID(),
                "Brand",
                "",
                "US",
                null,
                null,
                true,
                true,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                1L,
                "brand-check");
        CatalogCategory category = new CatalogCategory(
                UUID.randomUUID(),
                "Category",
                "",
                null,
                "category",
                1,
                0,
                true,
                null,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                1L,
                "category-check");
        OffsetDateTime now = OffsetDateTime.now();
        return new CatalogProductPayload(
                productId,
                "SKU-123",
                "Product",
                "Product description",
                "Short description",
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
                List.<CatalogVariant>of(),
                List.<CatalogImage>of(),
                List.of("tag"),
                Map.of("terrain", "all-mountain"));
    }
}
