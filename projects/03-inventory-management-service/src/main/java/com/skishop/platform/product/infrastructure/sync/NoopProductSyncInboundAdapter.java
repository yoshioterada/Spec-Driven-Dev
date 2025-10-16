package com.skishop.platform.product.infrastructure.sync;

import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;

/**
 * Phase A stub that will be replaced with Service Bus and REST ingestion in Phase B.
 */
public class NoopProductSyncInboundAdapter implements ProductSyncInboundPort {

    @Override
    public ProductSyncResult syncProduct(CatalogProductPayload payload, ProductSyncMetadata metadata) {
        throw new UnsupportedOperationException("Product sync is not yet implemented. Enable in Phase B.");
    }

    @Override
    public void handleCatalogSnapshot() {
        throw new UnsupportedOperationException("Product sync is not yet implemented. Enable in Phase B.");
    }
}
