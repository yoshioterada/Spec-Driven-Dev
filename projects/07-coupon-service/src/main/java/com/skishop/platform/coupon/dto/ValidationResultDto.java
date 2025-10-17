package com.skishop.platform.coupon.dto;

import java.math.BigDecimal;

public record ValidationResultDto(
    boolean valid,
    String couponId,
    BigDecimal discountAmount,
    String message
) {
}
