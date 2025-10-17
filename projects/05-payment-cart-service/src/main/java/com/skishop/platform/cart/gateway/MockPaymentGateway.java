package com.skishop.platform.cart.gateway;

import com.github.f4b6a3.ulid.UlidCreator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Mock payment gateway implementation for development and testing.
 * Spec: §1.1, §2.1, §3.2 - Payment gateway placeholder
 * 
 * In production, replace with actual Stripe/Adyen implementation.
 */
@Component
public class MockPaymentGateway implements PaymentGateway {
    
    private static final Logger log = LoggerFactory.getLogger(MockPaymentGateway.class);
    
    @Override
    public PaymentAuthorizationResponse authorize(PaymentAuthorizationRequest request) {
        log.info("Mock payment authorization for cart: {}, amount: {} {}",
            request.cartId(), request.amount(), request.currency());
        
        // Simulate authorization with 95% success rate
        if (Math.random() < 0.95) {
            String paymentIntentId = "pi_" + UlidCreator.getUlid().toString();
            OffsetDateTime expiresAt = OffsetDateTime.now().plusMinutes(30);
            
            log.info("Mock authorization successful: {}", paymentIntentId);
            return PaymentAuthorizationResponse.success(
                paymentIntentId,
                request.amount(),
                request.currency(),
                expiresAt
            );
        } else {
            log.warn("Mock authorization failed for cart: {}", request.cartId());
            return PaymentAuthorizationResponse.failure(
                "INSUFFICIENT_FUNDS",
                "Mock payment declined"
            );
        }
    }
    
    @Override
    public boolean capture(String paymentIntentId, BigDecimal amount, String currency) {
        log.info("Mock payment capture: {}, amount: {} {}", paymentIntentId, amount, currency);
        // Simulate 98% success rate
        boolean success = Math.random() < 0.98;
        log.info("Mock capture {}: {}", success ? "successful" : "failed", paymentIntentId);
        return success;
    }
    
    @Override
    public boolean voidAuthorization(String paymentIntentId) {
        log.info("Mock payment void: {}", paymentIntentId);
        // Always succeed for void in mock
        return true;
    }
}
