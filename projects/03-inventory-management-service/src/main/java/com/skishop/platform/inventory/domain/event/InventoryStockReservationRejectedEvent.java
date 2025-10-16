package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockReservationRejectedEvent(
        String orderId,
        String sku,
        String warehouseId,
        String reason,
        OffsetDateTime occurredAt) {}
