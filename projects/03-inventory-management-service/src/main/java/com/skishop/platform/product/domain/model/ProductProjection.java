package com.skishop.platform.product.domain.model;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * Internal representation of a product projection row.
 */
public record ProductProjection(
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
    public ProductProjection {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sku, "sku");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(categoryId, "categoryId");
        Objects.requireNonNull(brandId, "brandId");
        Objects.requireNonNull(publishStatus, "publishStatus");
    }
}
