package com.skishop.platform.cart.controller;

import com.skishop.platform.cart.dto.CartDetailDto;
import com.skishop.platform.cart.gateway.PaymentGateway;
import com.skishop.platform.cart.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * REST controller for payment operations.
 * Spec: §6.3 - Payment intent API for capture and void operations
 */
@RestController
@Tag(name = "Payments", description = "Payment authorization, capture, and void operations")
public class CartPaymentController {
    
    private final CartService cartService;
    private final PaymentGateway paymentGateway;
    
    public CartPaymentController(CartService cartService, PaymentGateway paymentGateway) {
        this.cartService = cartService;
        this.paymentGateway = paymentGateway;
    }
    
    /**
     * Add payment allocation to cart.
     * Spec: §6.1 - POST /api/v1/carts/{cartId}/payments
     */
    @PostMapping("/api/v1/carts/{cartId}/payments")
    @Operation(summary = "Add payment method", description = "Adds a payment method allocation to the cart")
    public ResponseEntity<CartDetailDto> addPaymentMethod(
            @PathVariable String cartId,
            @RequestBody AddPaymentRequest request) {
        
        CartDetailDto cart = cartService.addPaymentMethod(cartId, request);
        return ResponseEntity.ok(cart);
    }
    
    /**
     * Remove payment allocation from cart.
     * Spec: §6.1 - DELETE /api/v1/carts/{cartId}/payments/{paymentId}
     */
    @DeleteMapping("/api/v1/carts/{cartId}/payments/{paymentId}")
    @Operation(summary = "Remove payment method", description = "Removes a payment method from the cart")
    public ResponseEntity<Void> removePaymentMethod(
            @PathVariable String cartId,
            @PathVariable String paymentId) {
        
        cartService.removePaymentMethod(cartId, paymentId);
        return ResponseEntity.noContent().build();
    }
    
    /**
     * Capture authorized payment.
     * Spec: §6.3 - POST /api/v1/payments/{paymentIntentId}/capture
     */
    @PostMapping("/api/v1/payments/{paymentIntentId}/capture")
    @Operation(summary = "Capture payment", description = "Captures an authorized payment")
    public ResponseEntity<PaymentCaptureResponse> capturePayment(
            @PathVariable String paymentIntentId,
            @RequestBody CapturePaymentRequest request) {
        
        boolean success = paymentGateway.capture(
            paymentIntentId, 
            request.amount(), 
            "USD"
        );
        
        return ResponseEntity.accepted().body(
            new PaymentCaptureResponse(paymentIntentId, success, request.orderId())
        );
    }
    
    /**
     * Void authorized payment.
     * Spec: §6.3 - POST /api/v1/payments/{paymentIntentId}/void
     */
    @PostMapping("/api/v1/payments/{paymentIntentId}/void")
    @Operation(summary = "Void payment", description = "Voids an authorized payment")
    public ResponseEntity<PaymentVoidResponse> voidPayment(
            @PathVariable String paymentIntentId) {
        
        boolean success = paymentGateway.voidAuthorization(paymentIntentId);
        
        return ResponseEntity.accepted().body(
            new PaymentVoidResponse(paymentIntentId, success)
        );
    }
    
    /**
     * Get payment intent status.
     * Spec: §6.3 - GET /api/v1/payments/{paymentIntentId}
     */
    @GetMapping("/api/v1/payments/{paymentIntentId}")
    @Operation(summary = "Get payment status", description = "Retrieves payment intent status")
    public ResponseEntity<PaymentStatusResponse> getPaymentStatus(
            @PathVariable String paymentIntentId) {
        
        // In production, this would query payment gateway or local state
        return ResponseEntity.ok(
            new PaymentStatusResponse(paymentIntentId, "AUTHORIZED", null)
        );
    }
    
    // Request/Response DTOs
    public record AddPaymentRequest(String method, BigDecimal amount, String token) {}
    public record CapturePaymentRequest(BigDecimal amount, String orderId) {}
    public record PaymentCaptureResponse(String paymentIntentId, boolean captured, String orderId) {}
    public record PaymentVoidResponse(String paymentIntentId, boolean voided) {}
    public record PaymentStatusResponse(String paymentIntentId, String status, String errorMessage) {}
}
