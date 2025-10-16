package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;

public record InventoryStockReservationExpiredEvent(
        String reservationId,
        String orderId,
        String sku,
        String warehouseId,
        int releasedQuantity,
        OffsetDateTime expiredAt) {}
