package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockReservedEvent(
        String reservationId,
        String orderId,
        String sku,
        String warehouseId,
        int quantity,
        int ttlSeconds,
        OffsetDateTime expiresAt,
        OffsetDateTime occurredAt) {}
