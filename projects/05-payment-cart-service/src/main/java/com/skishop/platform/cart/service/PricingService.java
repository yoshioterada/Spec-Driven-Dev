package com.skishop.platform.cart.service;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pricing service for calculating taxes and discounts.
 * In a real implementation, this would integrate with external pricing services.
 */
@Service
public class PricingService {

    private static final BigDecimal TAX_RATE = new BigDecimal("0.10"); // 10% tax rate

    /**
     * Calculate tax for a subtotal.
     */
    public BigDecimal calculateTax(BigDecimal subtotal) {
        if (subtotal == null || subtotal.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        return subtotal.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculate discount for a coupon code.
     * Placeholder implementation.
     */
    public BigDecimal calculateCouponDiscount(String couponCode, BigDecimal merchandiseTotal) {
        // Placeholder: 10% discount
        return merchandiseTotal.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP);
    }
}
