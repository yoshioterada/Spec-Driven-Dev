package com.skishop.platform.inventory.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockAdjustmentEntity.AdjustmentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record StockAdjustmentRequest(
        @NotBlank String sku,
        @NotBlank String warehouseId,
        @NotNull Integer delta,
        AdjustmentType adjustmentType,
        @JsonInclude(JsonInclude.Include.NON_NULL) String reason,
        @JsonInclude(JsonInclude.Include.NON_NULL) String actorHash,
        @JsonInclude(JsonInclude.Include.NON_NULL) String correlationId) {

    public AdjustmentType toAdjustmentType() {
        return adjustmentType != null ? adjustmentType : AdjustmentType.ON_HAND;
    }
}
