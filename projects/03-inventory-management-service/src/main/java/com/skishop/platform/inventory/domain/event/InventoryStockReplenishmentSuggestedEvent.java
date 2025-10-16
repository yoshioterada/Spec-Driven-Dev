package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockReplenishmentSuggestedEvent(
        String suggestionId,
        String sku,
        String warehouseId,
        String channel,
        int suggestedQuantity,
        int safetyStock,
        int availableQuantity,
        Integer leadTimeDays,
        String reason,
        OffsetDateTime occurredAt) {}
