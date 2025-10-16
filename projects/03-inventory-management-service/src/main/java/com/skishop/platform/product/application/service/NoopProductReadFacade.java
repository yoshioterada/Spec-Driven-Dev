package com.skishop.platform.product.application.service;

import com.skishop.platform.product.api.ProductReadFacade;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Default fallback used when the product module is disabled via feature flag or configuration toggle. Returning empty
 * responses ensures existing inventory functionality is unaffected while the projection module remains dormant.
 */
public class NoopProductReadFacade implements ProductReadFacade {

    @Override
    public Optional<ProductView> findBySku(String sku) {
        return Optional.empty();
    }

    @Override
    public List<ProductView> findBySkus(Collection<String> skus) {
        return Collections.emptyList();
    }
}
