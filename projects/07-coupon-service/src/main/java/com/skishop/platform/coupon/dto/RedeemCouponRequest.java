package com.skishop.platform.coupon.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record RedeemCouponRequest(
    @NotBlank(message = "Coupon code is required")
    String couponCode,

    @NotBlank(message = "Customer ID is required")
    String customerId,

    @NotBlank(message = "Order ID is required")
    String orderId,

    @NotNull(message = "Discount value is required")
    BigDecimal discountValue
) {
}
