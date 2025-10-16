package com.skishop.platform.sales.application.dto;

import java.math.BigDecimal;

public record MoneyDto(
    String currency,
    BigDecimal value
) {}
