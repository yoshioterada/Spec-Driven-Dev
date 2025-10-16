package com.skishop.platform.sales.application.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record CreateOrderLineRequest(
    @NotNull String sku,
    @NotNull @Positive Integer quantity,
    @NotNull String unitPriceCurrency,
    @NotNull BigDecimal unitPriceValue,
    String discountCurrency,
    BigDecimal discountValue,
    String reservationId
) {}
