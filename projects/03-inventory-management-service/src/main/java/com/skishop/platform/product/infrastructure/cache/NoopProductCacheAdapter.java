package com.skishop.platform.product.infrastructure.cache;

import com.skishop.platform.product.application.port.out.ProductCachePort;
import java.util.Collection;

/**
 * Placeholder cache adapter. Phase B will provide a Redis-backed implementation; meanwhile, this keeps the
 * architecture ready and satisfies the module wiring contract.
 */
public class NoopProductCacheAdapter implements ProductCachePort {

    @Override
    public void evictBySku(String sku) {
        // no-op
    }

    @Override
    public void evictBySkus(Collection<String> skus) {
        // no-op
    }
}
