package com.skishop.platform.aiadvise.event;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Event DTO for Order.Order.Created events consumed from Sales Management Service.
 */
public record OrderCreatedEvent(
    String id,
    String type,
    Instant occurredAt,
    String producer,
    String schemaVersion,
    String correlationId,
    String traceId,
    OrderCreatedPayload payload
) {
    public record OrderCreatedPayload(
        String orderId,
        String customerHash,
        String orderChannel,
        List<OrderLineItem> lineItems,
        List<String> reservationReferences
    ) {}
    
    public record OrderLineItem(
        String skuId,
        int quantity,
        String category
    ) {}
}
