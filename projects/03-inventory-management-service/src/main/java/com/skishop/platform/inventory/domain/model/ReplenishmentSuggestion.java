package com.skishop.platform.inventory.domain.model;

import java.time.OffsetDateTime;

public record ReplenishmentSuggestion(
        String id,
        String sku,
        String warehouseId,
        String channel,
        int suggestedQuantity,
        int safetyStock,
        int availableQuantity,
        Status status,
        String reason,
        Integer leadTimeDays,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public enum Status {
        OPEN,
        RESOLVED
    }
}
