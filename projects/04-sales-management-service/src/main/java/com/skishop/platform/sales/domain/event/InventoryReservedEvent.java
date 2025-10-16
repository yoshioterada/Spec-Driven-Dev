package com.skishop.platform.sales.domain.event;

public record InventoryReservedEvent(
    String eventId,
    String reservationId,
    String orderId,
    String sku,
    Integer reservedQty,
    Integer ttlSeconds,
    String correlationId,
    String traceId
) {}
