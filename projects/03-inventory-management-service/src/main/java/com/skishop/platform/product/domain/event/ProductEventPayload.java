package com.skishop.platform.product.domain.event;

import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ProductEventPayload(
        UUID productId,
        String sku,
        String name,
        UUID brandId,
        UUID categoryId,
        PublishStatus publishStatus,
        boolean active,
        boolean featured,
        boolean discontinued,
        boolean shadowCopy,
        BigDecimal basePrice,
        BigDecimal salePrice,
        BigDecimal costPrice,
        OffsetDateTime updatedAt,
        int version) {}
