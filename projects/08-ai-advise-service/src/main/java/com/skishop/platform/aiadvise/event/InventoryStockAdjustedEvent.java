package com.skishop.platform.aiadvise.event;

import java.time.Instant;

/**
 * Event DTO for Inventory.Stock.Adjusted events consumed from Inventory Management Service.
 */
public record InventoryStockAdjustedEvent(
    String id,
    String type,
    Instant occurredAt,
    String producer,
    String schemaVersion,
    String correlationId,
    String traceId,
    InventoryStockAdjustedPayload payload
) {
    public record InventoryStockAdjustedPayload(
        String skuId,
        String warehouseId,
        int availableQuantity,
        boolean safetyStockIndicator,
        String adjustmentReason
    ) {}
}
