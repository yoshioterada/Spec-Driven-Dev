package com.skishop.platform.sales.domain.event.inbound;

import java.math.BigDecimal;

/**
 * Event received when RMA is closed.
 * Spec: §2.3.1 - Return.RMA.Closed
 */
public record RMAClosedEvent(
    String rmaId,
    String orderId,
    String resolution,
    int restockableQty,
    BigDecimal refundAmount,
    String currency,
    String occurredAt,
    String correlationId,
    String traceId
) {
}
