package com.skishop.platform.sales.domain.event.inbound;

/**
 * Event received when inventory confirms a reservation.
 * Spec: §2.3.1 - Inventory.Stock.Confirmed
 */
public record InventoryStockConfirmedEvent(
    String reservationId,
    int confirmedQty,
    String occurredAt
) {
}
