package com.skishop.platform.product.infrastructure.persistence;

import com.skishop.platform.product.application.port.out.ProductProjectionPort;
import com.skishop.platform.product.domain.model.ProductProjection;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Phase A placeholder that intentionally returns empty results. It allows the rest of the service to depend on the port
 * without hitting the database until Phase B wiring is completed.
 */
public class NoopProductProjectionRepository implements ProductProjectionPort {

    @Override
    public Optional<ProductProjection> findBySku(String sku) {
        return Optional.empty();
    }

    @Override
    public List<ProductProjection> findBySkus(Collection<String> skus) {
        return Collections.emptyList();
    }
}
