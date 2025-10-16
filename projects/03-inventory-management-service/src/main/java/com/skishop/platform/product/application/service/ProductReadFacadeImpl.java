package com.skishop.platform.product.application.service;

import com.skishop.platform.product.api.ProductReadFacade;
import com.skishop.platform.product.application.port.out.ProductProjectionPort;
import com.skishop.platform.product.domain.model.ProductProjection;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Default implementation that maps domain projections to the facade view. The class currently relies on a no-op
 * repository but is structured to remain unchanged when the real persistence adapter is introduced in Phase B.
 */
public class ProductReadFacadeImpl implements ProductReadFacade {

    private final ProductProjectionPort projectionPort;

    public ProductReadFacadeImpl(ProductProjectionPort projectionPort) {
        this.projectionPort = projectionPort;
    }

    @Override
    public Optional<ProductView> findBySku(String sku) {
        return projectionPort.findBySku(sku).map(ProductReadFacadeImpl::map);
    }

    @Override
    public List<ProductView> findBySkus(Collection<String> skus) {
        return projectionPort.findBySkus(skus).stream().map(ProductReadFacadeImpl::map).collect(Collectors.toList());
    }

    private static ProductView map(ProductProjection projection) {
        OffsetDateTime ingestedAt = projection.ingestedAt();
        OffsetDateTime lastSyncedAt = projection.lastSyncedAt();
        return new ProductView(
            projection.id(),
            projection.sku(),
            projection.name(),
            projection.categoryId(),
            projection.brandId(),
            projection.active(),
            projection.publishStatus(),
            ingestedAt,
            lastSyncedAt
        );
    }
}
