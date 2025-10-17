package com.skishop.platform.cart.event.inbound;

/**
 * Inbound event: Order.Order.Canceled
 * Spec: §2.3.1 - Releases captured payment holds if necessary, clears cart associations
 */
public record OrderCanceledEvent(
    String orderId,
    String cartId,
    String reason,
    String traceId
) {}
