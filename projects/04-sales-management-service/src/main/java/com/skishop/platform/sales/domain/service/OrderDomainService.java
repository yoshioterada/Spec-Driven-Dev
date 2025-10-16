package com.skishop.platform.sales.domain.service;

import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;

/**
 * Domain service for order state transitions and business rules.
 * Enforces order lifecycle constraints and maintains audit history.
 */
@Service
public class OrderDomainService {
    
    private static final Logger log = LoggerFactory.getLogger(OrderDomainService.class);
    
    private final OrderHistoryRepository orderHistoryRepository;
    
    public OrderDomainService(OrderHistoryRepository orderHistoryRepository) {
        this.orderHistoryRepository = orderHistoryRepository;
    }
    
    /**
     * Transition order to a new status with audit logging.
     */
    @Transactional
    public void transitionOrderStatus(Order order, OrderStatus newStatus, String actor, String reason) {
        OrderStatus oldStatus = order.getStatus();
        
        // Validate state transition
        validateStatusTransition(oldStatus, newStatus);
        
        // Update order status
        order.updateStatus(newStatus);
        
        // Record history
        OrderHistory history = new OrderHistory(
            order.getId(),
            "OrderStatusChanged",
            oldStatus.toString(),
            newStatus.toString(),
            actor
        );
        history.setReason(reason);
        orderHistoryRepository.save(history);
        
        log.info("Order {} transitioned from {} to {} by {}", 
                 order.getId(), oldStatus, newStatus, actor);
    }
    
    /**
     * Mark payment as authorized.
     */
    @Transactional
    public void authorizePayment(OrderPayment payment, ZonedDateTime timestamp) {
        payment.markAuthorized(timestamp);
        
        OrderHistory history = new OrderHistory(
            payment.getOrder().getId(),
            "PaymentAuthorized",
            null,
            payment.getStatus().toString(),
            "system"
        );
        history.addMetadata("paymentIntentId", payment.getPaymentIntentId());
        history.addMetadata("amount", payment.getAmount().getValue());
        orderHistoryRepository.save(history);
        
        log.info("Payment authorized for order {}: {}", 
                 payment.getOrder().getId(), payment.getPaymentIntentId());
    }
    
    /**
     * Update order line status and record history.
     */
    @Transactional
    public void updateLineStatus(Order order, OrderLine line, OrderLineStatus newStatus, String reason) {
        OrderLineStatus oldStatus = line.getStatus();
        line.updateStatus(newStatus);
        
        OrderHistory history = new OrderHistory(
            order.getId(),
            "OrderLineStatusChanged",
            oldStatus.toString(),
            newStatus.toString(),
            "system"
        );
        history.setReason(reason);
        history.addMetadata("sku", line.getSku());
        history.addMetadata("reservationId", line.getReservationId());
        orderHistoryRepository.save(history);
        
        log.info("Order {} line {} status changed from {} to {}", 
                 order.getId(), line.getSku(), oldStatus, newStatus);
    }
    
    /**
     * Validate that a status transition is allowed.
     */
    private void validateStatusTransition(OrderStatus from, OrderStatus to) {
        // Basic validation - can be extended with a state machine
        if (from == OrderStatus.COMPLETED || from == OrderStatus.CANCELED) {
            throw new IllegalStateException(
                "Cannot transition from terminal status: " + from);
        }
        
        // Add more transition rules as needed
        log.debug("Validated transition from {} to {}", from, to);
    }
}
