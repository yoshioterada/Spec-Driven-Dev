package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.domain.model.StockAdjustment;
import java.time.OffsetDateTime;

public record StockAdjustmentResponse(
        String id,
        String sku,
        String warehouseId,
        String channel,
        int deltaQuantity,
        StockAdjustment.AdjustmentType adjustmentType,
        String reason,
        String actorHash,
        OffsetDateTime createdAt) {

    public static StockAdjustmentResponse from(StockAdjustment adjustment) {
        return new StockAdjustmentResponse(
                adjustment.id(),
                adjustment.sku(),
                adjustment.warehouseId(),
                adjustment.channel(),
                adjustment.deltaQuantity(),
                adjustment.adjustmentType(),
                adjustment.reason(),
                adjustment.actorHash(),
                adjustment.createdAt());
    }
}
