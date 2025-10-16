package com.skishop.platform.sales.domain.event.inbound;

import java.math.BigDecimal;
import java.util.List;

/**
 * Event received when cart is checked out.
 * Spec: §2.3.1 - Cart.Cart.CheckedOut
 * 
 * This event triggers the order saga workflow.
 */
public record CartCheckedOutEvent(
    String cartId,
    String customerId,
    List<LineItem> lines,
    List<String> reservations,
    String paymentIntentId,
    BigDecimal total,
    String currency,
    String traceId,
    String correlationId,
    String occurredAt
) {
    public record LineItem(
        String sku,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal discount,
        String reservationId
    ) {}
}
