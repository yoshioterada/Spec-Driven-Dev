package com.skishop.platform.sales.application.query;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Read-optimized view of an order for CQRS query side.
 * Spec: §1.2, §3.1 - High-volume read projections with Redis caching.
 * 
 * This is a denormalized representation optimized for fast queries.
 */
public record OrderView(
    String orderId,
    String customerId,
    String cartId,
    String status,
    BigDecimal grandTotal,
    String currency,
    ZonedDateTime createdAt,
    ZonedDateTime updatedAt,
    List<LineView> lines,
    PaymentSummary paymentSummary,
    List<ShipmentView> shipments
) {
    public record LineView(
        String lineId,
        String sku,
        int quantity,
        String status,
        BigDecimal unitPrice,
        String reservationId
    ) {}
    
    public record PaymentSummary(
        String status,
        BigDecimal authorizedAmount,
        BigDecimal capturedAmount,
        ZonedDateTime authorizedAt,
        ZonedDateTime capturedAt
    ) {}
    
    public record ShipmentView(
        String shipmentId,
        String status,
        String trackingNumber,
        String carrier,
        ZonedDateTime estimatedDelivery
    ) {}
}
