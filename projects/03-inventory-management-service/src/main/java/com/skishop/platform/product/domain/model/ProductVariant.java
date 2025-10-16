package com.skishop.platform.product.domain.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

public record ProductVariant(
        UUID id,
        UUID productId,
        String variantType,
        String variantValue,
        String sku,
        BigDecimal additionalPrice,
        boolean defaultVariant,
        Integer stockQuantity,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public ProductVariant {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(variantType, "variantType");
        Objects.requireNonNull(variantValue, "variantValue");
        additionalPrice = additionalPrice == null ? BigDecimal.ZERO : additionalPrice;
        stockQuantity = stockQuantity == null ? 0 : stockQuantity;
    }
}
