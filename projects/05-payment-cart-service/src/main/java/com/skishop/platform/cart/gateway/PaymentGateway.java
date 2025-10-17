package com.skishop.platform.cart.gateway;

/**
 * Payment gateway abstraction for authorization, capture, and void operations.
 * Spec: §1.1, §2.1, §3.2 - Payment gateway integration
 * 
 * In production, this would be implemented by Stripe/Adyen adapters.
 */
public interface PaymentGateway {
    
    /**
     * Authorize a payment without capturing funds.
     * 
     * @param request The authorization request
     * @return The authorization response
     */
    PaymentAuthorizationResponse authorize(PaymentAuthorizationRequest request);
    
    /**
     * Capture previously authorized funds.
     * 
     * @param paymentIntentId The payment intent ID
     * @param amount The amount to capture
     * @param currency The currency
     * @return True if capture successful
     */
    boolean capture(String paymentIntentId, java.math.BigDecimal amount, String currency);
    
    /**
     * Void/cancel a payment authorization.
     * 
     * @param paymentIntentId The payment intent ID
     * @return True if void successful
     */
    boolean voidAuthorization(String paymentIntentId);
}
