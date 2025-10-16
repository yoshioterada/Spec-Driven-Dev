package com.skishop.platform.product.domain.model;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

public record ProductImage(
        UUID id,
        UUID productId,
        String imageUrl,
        String altText,
        String imageType,
        Integer sortOrder,
        boolean primary,
        String etag,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public ProductImage {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(imageUrl, "imageUrl");
        sortOrder = sortOrder == null ? 0 : sortOrder;
    }
}
