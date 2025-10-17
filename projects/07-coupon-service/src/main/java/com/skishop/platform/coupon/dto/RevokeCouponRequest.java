package com.skishop.platform.coupon.dto;

import jakarta.validation.constraints.NotBlank;

public record RevokeCouponRequest(
    @NotBlank(message = "Reason is required")
    String reason
) {
}
