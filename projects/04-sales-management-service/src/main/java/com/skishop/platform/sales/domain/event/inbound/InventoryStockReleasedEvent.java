package com.skishop.platform.sales.domain.event.inbound;

/**
 * Event received when inventory releases a reservation.
 * Spec: §2.3.1 - Inventory.Stock.Released
 */
public record InventoryStockReleasedEvent(
    String reservationId,
    int releasedQty,
    String reason,
    String occurredAt
) {
}
