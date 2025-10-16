package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockReleasedEvent(
        String reservationId,
        String orderId,
        String sku,
        String warehouseId,
        int releasedQuantity,
        String reason,
        OffsetDateTime occurredAt) {}
