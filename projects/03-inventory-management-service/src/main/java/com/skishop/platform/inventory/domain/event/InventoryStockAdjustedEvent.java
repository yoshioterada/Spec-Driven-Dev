package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockAdjustedEvent(
        String adjustmentId,
        String sku,
        String warehouseId,
        String channel,
        int deltaQuantity,
        int availableQuantity,
        int totalQuantity,
        String reason,
        String actorHash,
        OffsetDateTime occurredAt) {}
