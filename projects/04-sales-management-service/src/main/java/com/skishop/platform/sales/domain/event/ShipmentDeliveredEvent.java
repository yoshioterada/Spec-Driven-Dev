package com.skishop.platform.sales.domain.event;

import java.time.ZonedDateTime;

public record ShipmentDeliveredEvent(
    String eventId,
    String shipmentId,
    String orderId,
    ZonedDateTime deliveryTimestamp,
    String status,
    String correlationId,
    String traceId
) {}
