package com.skishop.platform.sales.domain.event.inbound;

/**
 * Event received when inventory reservation expires.
 * Spec: §2.3.1 - Inventory.Stock.ReservationExpired
 */
public record InventoryStockReservationExpiredEvent(
    String reservationId,
    String reason,
    String occurredAt
) {
}
