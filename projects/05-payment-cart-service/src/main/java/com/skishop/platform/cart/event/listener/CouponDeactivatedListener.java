package com.skishop.platform.cart.event.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.event.inbound.CouponDeactivatedEvent;
import com.skishop.platform.cart.repository.CartRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Listener for Pricing.Coupon.Deactivated events.
 * Spec: §2.3.1 - Removes coupon from affected carts, emits telemetry
 * 
 * In production, this would be annotated with @ServiceBusListener
 */
@Component
public class CouponDeactivatedListener {
    
    private static final Logger log = LoggerFactory.getLogger(CouponDeactivatedListener.class);
    
    private final CartRepository cartRepository;
    private final ObjectMapper objectMapper;
    
    public CouponDeactivatedListener(
            CartRepository cartRepository,
            ObjectMapper objectMapper) {
        this.cartRepository = cartRepository;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Handle Pricing.Coupon.Deactivated event.
     * Removes deactivated coupon from all affected carts.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "pricing.coupon.v1", containerFactory = "serviceBusContainerFactory")
     */
    @Transactional
    public void handleCouponDeactivated(String messageBody) {
        try {
            CouponDeactivatedEvent event = objectMapper.readValue(
                messageBody, CouponDeactivatedEvent.class);
            
            log.info("Processing Pricing.Coupon.Deactivated: {} (reason: {})",
                event.couponCode(), event.reason());
            
            // Find all carts with this coupon
            List<Cart> affectedCarts = cartRepository.findAll().stream()
                .filter(cart -> cart.getCoupons().stream()
                    .anyMatch(c -> c.getCouponCode().equals(event.couponCode())))
                .toList();
            
            log.info("Found {} carts affected by coupon deactivation: {}", 
                affectedCarts.size(), event.couponCode());
            
            // Remove coupon from affected carts
            for (Cart cart : affectedCarts) {
                cart.getCoupons().removeIf(c -> c.getCouponCode().equals(event.couponCode()));
                cartRepository.save(cart);
            }
            
        } catch (Exception e) {
            log.error("Failed to process coupon deactivated event", e);
            throw new RuntimeException("Event processing failed", e);
        }
    }
}
