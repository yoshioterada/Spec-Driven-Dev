package com.skishop.platform.sales.domain.event;

import java.math.BigDecimal;
import java.util.List;

public record CartCheckedOutEvent(
    String eventId,
    String cartId,
    String customerId,
    List<CartLineItem> lines,
    List<String> reservationIds,
    String paymentIntentId,
    MoneyData total,
    String correlationId,
    String traceId
) {
    public record CartLineItem(
        String sku,
        Integer quantity,
        MoneyData unitPrice,
        MoneyData discount,
        String reservationId
    ) {}
    
    public record MoneyData(
        String currency,
        BigDecimal value
    ) {}
}
