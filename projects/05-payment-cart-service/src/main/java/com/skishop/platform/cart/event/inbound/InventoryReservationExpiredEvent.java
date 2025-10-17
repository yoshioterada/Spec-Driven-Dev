package com.skishop.platform.cart.event.inbound;

import java.time.OffsetDateTime;

/**
 * Inbound event: Inventory.Stock.ReservationExpired
 * Spec: §2.3.1 - Notifies cart that inventory reservation has expired
 */
public record InventoryReservationExpiredEvent(
    String reservationId,
    String cartId,
    String reason,
    OffsetDateTime expireAt
) {}
