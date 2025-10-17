package com.skishop.platform.coupon.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ValidateCouponRequest(
    @NotBlank(message = "Coupon code is required")
    String couponCode,

    @NotBlank(message = "Customer ID is required")
    String customerId,

    @NotNull(message = "Cart total is required")
    BigDecimal cartTotal
) {
}
