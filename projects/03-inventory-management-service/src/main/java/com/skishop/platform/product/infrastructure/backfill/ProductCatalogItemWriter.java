package com.skishop.platform.product.infrastructure.backfill;

import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;

public class ProductCatalogItemWriter implements ItemWriter<CatalogProductPayload> {

    private static final Logger log = LoggerFactory.getLogger(ProductCatalogItemWriter.class);

    private final ProductSyncInboundPort productSyncInboundPort;
    private final Clock clock;
    private final Counter successCounter;
    private final Counter failureCounter;

    public ProductCatalogItemWriter(
            ProductSyncInboundPort productSyncInboundPort, Clock clock, MeterRegistry meterRegistry) {
        this.productSyncInboundPort = productSyncInboundPort;
        this.clock = clock;
        this.successCounter = meterRegistry.counter("inventory.product.backfill.item.success.count");
        this.failureCounter = meterRegistry.counter("inventory.product.backfill.item.failure.count");
    }

    @Override
    public void write(@org.springframework.lang.NonNull Chunk<? extends CatalogProductPayload> chunk) {
        List<? extends CatalogProductPayload> items = chunk.getItems();
        for (CatalogProductPayload payload : items) {
            ProductSyncMetadata metadata = new ProductSyncMetadata(
                    "catalog-service",
                    "BACKFILL",
                    null,
                    null,
                    null,
                    OffsetDateTime.now(clock));
            try {
                ProductSyncResult result = productSyncInboundPort.syncProduct(payload, metadata);
                successCounter.increment();
                log.debug(
                        "Backfill sync completed productId={} outcome={}",
                        result.productId(),
                        result.outcome());
            } catch (Exception ex) {
                failureCounter.increment();
                log.error(
                        "Backfill sync failed for productId={} sku={} message={}",
                        payload.productId(),
                        payload.sku(),
                        ex.getMessage(),
                        ex);
                throw ex;
            }
        }
    }
}
