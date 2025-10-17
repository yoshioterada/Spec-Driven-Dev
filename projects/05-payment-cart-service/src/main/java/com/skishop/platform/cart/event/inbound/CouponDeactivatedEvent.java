package com.skishop.platform.cart.event.inbound;

import java.time.OffsetDateTime;

/**
 * Inbound event: Pricing.Coupon.Deactivated
 * Spec: §2.3.1 - Removes coupon from affected carts
 */
public record CouponDeactivatedEvent(
    String couponCode,
    String reason,
    OffsetDateTime effectiveAt
) {}
