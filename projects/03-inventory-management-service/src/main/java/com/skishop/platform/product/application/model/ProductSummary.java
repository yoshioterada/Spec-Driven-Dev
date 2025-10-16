package com.skishop.platform.product.application.model;

import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ProductSummary(
        UUID id,
        String sku,
        String name,
        PublishStatus publishStatus,
        boolean active,
        boolean featured,
        BigDecimal basePrice,
        BigDecimal salePrice,
        OffsetDateTime updatedAt) {}
