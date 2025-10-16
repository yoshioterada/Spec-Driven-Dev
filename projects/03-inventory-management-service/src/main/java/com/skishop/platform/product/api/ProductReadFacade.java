package com.skishop.platform.product.api;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Entry point for read-only access to the product projection module.
 * <p>
 * This facade exists to honour the extraction guardrails defined in Spec §9. All consumers inside the Inventory
 * service should depend on this contract instead of directly referencing infrastructure classes so that the module can
 * be promoted to an independent Product service without refactoring call-sites.
 * </p>
 */
public interface ProductReadFacade {

    Optional<ProductView> findBySku(String sku);

    List<ProductView> findBySkus(Collection<String> skus);

    /**
     * Lightweight immutable view of a product aggregate. Additional fields can be added in future phases provided they
     * remain backward compatible.
     */
    record ProductView(
        String id,
        String sku,
        String name,
        String categoryId,
        String brandId,
        boolean active,
        String publishStatus,
        OffsetDateTime ingestedAt,
        OffsetDateTime lastSyncedAt
    ) {
    }
}
