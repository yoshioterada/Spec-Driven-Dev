package com.skishop.platform.coupon.dto;

import jakarta.validation.constraints.NotBlank;

public record AssignCouponRequest(
    @NotBlank(message = "Customer ID is required")
    String customerId
) {
}
