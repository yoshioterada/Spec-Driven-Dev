package com.skishop.platform.sales.domain.event;

import java.time.ZonedDateTime;
import java.util.List;

public record ShipmentCreatedEvent(
    String eventId,
    String shipmentId,
    String orderId,
    String warehouseId,
    List<PackageInfo> packages,
    String correlationId,
    String traceId
) {
    public record PackageInfo(
        String packageNumber,
        String orderLineId,
        Integer quantity
    ) {}
}
