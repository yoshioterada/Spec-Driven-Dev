package com.skishop.platform.cart.event.inbound;

import java.math.BigDecimal;

/**
 * Inbound event: Loyalty.Points.Accrued
 * Spec: §2.3.1 - Updates projected balance for UI, refreshes cart spending limits
 */
public record LoyaltyPointsAccruedEvent(
    String userId,
    BigDecimal points,
    String source,
    String orderId
) {}
