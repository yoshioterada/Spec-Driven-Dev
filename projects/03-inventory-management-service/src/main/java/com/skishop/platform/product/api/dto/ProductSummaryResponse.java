package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductSummaryResponse(
        UUID id,
        String sku,
        String name,
        PublishStatus publishStatus,
        boolean active,
        boolean featured,
        BigDecimal basePrice,
        BigDecimal salePrice,
        OffsetDateTime updatedAt) {}
