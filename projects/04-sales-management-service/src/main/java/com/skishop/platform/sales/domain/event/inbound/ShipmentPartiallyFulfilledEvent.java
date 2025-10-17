package com.skishop.platform.sales.domain.event.inbound;

import java.util.List;

/**
 * Event received when shipment is partially fulfilled.
 * Spec: §2.3.1 - Fulfillment.ShipmentPartiallyFulfilled
 */
public record ShipmentPartiallyFulfilledEvent(
    String shipmentId,
    String orderId,
    List<LineStatus> lineStatuses,
    String occurredAt
) {
    public record LineStatus(String lineId, String status, int quantity) {}
}
