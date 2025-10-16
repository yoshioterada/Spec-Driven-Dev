package com.skishop.platform.product.application.port.in;

import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;

/**
 * Primary entry point for catalog driven synchronisation. Implementations will arrive in later phases; Phase A keeps the
 * contract handy so other modules can depend on the abstraction without leaking infrastructure details.
 */

public interface ProductSyncInboundPort {

    ProductSyncResult syncProduct(CatalogProductPayload payload, ProductSyncMetadata metadata);

    void handleCatalogSnapshot();
}
