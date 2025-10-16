package com.skishop.platform.sales.application.dto;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;

public record OrderResponse(
    String id,
    String customerId,
    String cartId,
    String status,
    MoneyDto grandTotal,
    MoneyDto authorizedAmount,
    MoneyDto capturedAmount,
    ZonedDateTime createdAt,
    ZonedDateTime updatedAt,
    Integer version,
    List<OrderLineDto> lines,
    List<OrderPaymentDto> payments
) {}
