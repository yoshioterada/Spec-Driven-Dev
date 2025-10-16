package com.skishop.platform.sales.application.compensation;

import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderLine;
import com.skishop.platform.sales.domain.model.OrderPayment;
import com.skishop.platform.sales.infrastructure.metrics.OrderMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Handles compensation workflows for failed order processing.
 * Spec: §2.3.1, §7.2 - Compensation logic for payment void and inventory release.
 * 
 * Coordinates rollback actions when order processing fails.
 */
@Service
public class OrderCompensationService {
    
    private static final Logger log = LoggerFactory.getLogger(OrderCompensationService.class);
    
    private final OrderMetrics orderMetrics;
    // Future: PaymentService and InventoryService would be injected here
    
    public OrderCompensationService(OrderMetrics orderMetrics) {
        this.orderMetrics = orderMetrics;
    }
    
    /**
     * Compensate for payment failure by releasing inventory reservations.
     * Called when payment authorization or capture fails.
     */
    public void compensatePaymentFailure(Order order) {
        log.warn("Compensating payment failure for order: {}", order.getId());
        
        try {
            // Release all inventory reservations
            for (OrderLine line : order.getLines()) {
                if (line.getReservationId() != null) {
                    releaseInventoryReservation(line.getReservationId(), order.getId());
                }
            }
            
            // Record compensation metric
            recordCompensationExecuted("payment_failure", order.getId());
            
            log.info("Payment failure compensation completed for order: {}", order.getId());
            
        } catch (Exception e) {
            log.error("Failed to compensate payment failure for order: {}", order.getId(), e);
            throw new CompensationException("Payment failure compensation failed", e);
        }
    }
    
    /**
     * Compensate for inventory failure by voiding payment authorization.
     * Called when inventory reservation expires or is released.
     */
    public void compensateInventoryFailure(Order order) {
        log.warn("Compensating inventory failure for order: {}", order.getId());
        
        try {
            // Void all payment authorizations
            for (OrderPayment payment : order.getPayments()) {
                if (payment.getAuthorizedAt() != null && payment.getCapturedAt() == null) {
                    voidPaymentAuthorization(payment.getPaymentIntentId(), order.getId());
                }
            }
            
            // Record compensation metric
            recordCompensationExecuted("inventory_failure", order.getId());
            
            log.info("Inventory failure compensation completed for order: {}", order.getId());
            
        } catch (Exception e) {
            log.error("Failed to compensate inventory failure for order: {}", order.getId(), e);
            throw new CompensationException("Inventory failure compensation failed", e);
        }
    }
    
    /**
     * Full order cancellation compensation.
     * Releases inventory and voids payments.
     */
    public void compensateOrderCancellation(Order order) {
        log.info("Compensating order cancellation for order: {}", order.getId());
        
        try {
            // Release inventory
            compensatePaymentFailure(order);
            
            // Void payments
            compensateInventoryFailure(order);
            
            recordCompensationExecuted("order_cancellation", order.getId());
            
            log.info("Order cancellation compensation completed for order: {}", order.getId());
            
        } catch (Exception e) {
            log.error("Failed to compensate order cancellation for order: {}", order.getId(), e);
            throw new CompensationException("Order cancellation compensation failed", e);
        }
    }
    
    /**
     * Release inventory reservation.
     * In production, this would call InventoryService via REST or messaging.
     */
    private void releaseInventoryReservation(String reservationId, String orderId) {
        log.info("Releasing inventory reservation: {} for order: {}", reservationId, orderId);
        // TODO: Call InventoryService.releaseReservation(reservationId)
        // For now, just log the action
    }
    
    /**
     * Void payment authorization.
     * In production, this would call PaymentService via REST or messaging.
     */
    private void voidPaymentAuthorization(String paymentIntentId, String orderId) {
        log.info("Voiding payment authorization: {} for order: {}", paymentIntentId, orderId);
        // TODO: Call PaymentService.voidAuthorization(paymentIntentId)
        // For now, just log the action
    }
    
    /**
     * Record compensation execution metric.
     */
    private void recordCompensationExecuted(String reason, String orderId) {
        log.info("Recording compensation metric - reason: {}, order: {}", reason, orderId);
        // TODO: Add specific compensation metric
        // orderMetrics.recordCompensationExecuted(reason);
    }
    
    /**
     * Exception thrown when compensation fails.
     */
    public static class CompensationException extends RuntimeException {
        public CompensationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
