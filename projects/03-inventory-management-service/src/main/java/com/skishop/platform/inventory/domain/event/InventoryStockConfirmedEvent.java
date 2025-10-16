package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockConfirmedEvent(
        String reservationId,
        String orderId,
        String sku,
        String warehouseId,
        int confirmedQuantity,
        OffsetDateTime occurredAt) {}
