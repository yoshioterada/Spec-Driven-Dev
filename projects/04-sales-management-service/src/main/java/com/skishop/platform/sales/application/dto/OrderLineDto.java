package com.skishop.platform.sales.application.dto;

public record OrderLineDto(
    String id,
    String sku,
    String reservationId,
    Integer quantity,
    String status,
    MoneyDto unitPrice,
    MoneyDto discount
) {}
