package com.skishop.platform.sales.domain.event;

import java.util.List;

public record RMACreatedEvent(
    String eventId,
    String rmaId,
    String orderId,
    List<String> lineItemIds,
    String reason,
    String correlationId,
    String traceId
) {}
