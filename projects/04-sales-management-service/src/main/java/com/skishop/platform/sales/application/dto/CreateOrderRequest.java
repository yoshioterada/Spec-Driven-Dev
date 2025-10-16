package com.skishop.platform.sales.application.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

public record CreateOrderRequest(
    @NotNull String customerId,
    String cartId,
    @NotNull String grandTotalCurrency,
    @NotNull BigDecimal grandTotalValue,
    @NotEmpty @Valid List<CreateOrderLineRequest> lines,
    String paymentIntentId
) {}
