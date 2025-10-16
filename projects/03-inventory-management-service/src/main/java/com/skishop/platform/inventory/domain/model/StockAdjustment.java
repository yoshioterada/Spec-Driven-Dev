package com.skishop.platform.inventory.domain.model;

import java.time.OffsetDateTime;

public record StockAdjustment(
        String id,
        String sku,
        String warehouseId,
        String channel,
        int deltaQuantity,
        AdjustmentType adjustmentType,
        String reason,
        String actorHash,
        OffsetDateTime createdAt) {

    public enum AdjustmentType {
        ON_HAND,
        SAFETY_STOCK,
        DAMAGED
    }
}
