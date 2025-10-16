package com.skishop.platform.sales.domain.event.inbound;

import java.math.BigDecimal;

/**
 * Event received when RMA is closed.
 * Spec: §2.3.1 - Return.RMA.Closed
 */
public record RMAClosedEvent(
    String rmaId,
    int restockableQty,
    BigDecimal refundAmount,
    String currency,
    String occurredAt
) {
}
