package com.skishop.platform.sales.infrastructure.messaging.listener;

import com.skishop.platform.sales.domain.event.inbound.RMAClosedEvent;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderStatus;
import com.skishop.platform.sales.domain.service.OrderDomainService;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Listens for Return.RMA.Closed events.
 * Spec §2.3.1, Item #12 - Return/RMA handling.
 * 
 * Processes return completions and initiates refunds.
 */
@Component
public class ReturnEventListener {
    
    private static final Logger log = LoggerFactory.getLogger(ReturnEventListener.class);
    
    private final OrderRepository orderRepository;
    private final OrderDomainService orderDomainService;
    
    public ReturnEventListener(
            OrderRepository orderRepository,
            OrderDomainService orderDomainService) {
        this.orderRepository = orderRepository;
        this.orderDomainService = orderDomainService;
    }
    
    /**
     * Handle Return.RMA.Closed event.
     * Initiates refund workflow and updates order status.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "return.rma.closed.v1", containerFactory = "serviceBusContainerFactory")
     */
    @Transactional
    public void handleRMAClosed(RMAClosedEvent event) {
        log.info("Processing Return.RMA.Closed event for order: {} RMA: {}", 
            event.orderId(), event.rmaId());
        
        try {
            Optional<Order> orderOpt = orderRepository.findById(event.orderId());
            if (orderOpt.isEmpty()) {
                log.warn("Order not found: {}", event.orderId());
                return;
            }
            
            Order order = orderOpt.get();
            
            // Update order status
            orderDomainService.transitionOrderStatus(
                order,
                OrderStatus.RETURNED,
                "system",
                "RMA closed: " + event.resolution()
            );
            
            orderRepository.save(order);
            
            // Initiate refund workflow
            initiateRefund(order, event);
            
            // Reverse loyalty points if applicable
            reverseLoyaltyPoints(order, event);
            
            log.info("RMA {} processed for order: {}, refund initiated", 
                event.rmaId(), event.orderId());
            
        } catch (Exception e) {
            log.error("Failed to process RMA closed event for order: {}", event.orderId(), e);
            throw new RuntimeException("RMA processing failed", e);
        }
    }
    
    /**
     * Initiate refund via RefundService.
     * In production, this would call the actual RefundService.
     */
    private void initiateRefund(Order order, RMAClosedEvent event) {
        log.info("Initiating refund for order: {} amount: {}", 
            order.getId(), event.refundAmount());
        
        // TODO: Call RefundService to process refund
        // RefundService.initiateRefund(order.getId(), event.refundAmount());
        
        // Emit Order.Order.RefundInitiated event
        log.info("Order.Order.RefundInitiated event would be emitted here");
    }
    
    /**
     * Reverse loyalty points via LoyaltyService.
     * In production, this would call the actual LoyaltyService.
     */
    private void reverseLoyaltyPoints(Order order, RMAClosedEvent event) {
        log.info("Reversing loyalty points for order: {}", order.getId());
        
        // TODO: Call LoyaltyService to reverse points
        // LoyaltyService.reversePoints(order.getCustomerId(), pointsAmount);
        
        // Emit Loyalty.Points.Reversed event
        log.info("Loyalty.Points.Reversed event would be emitted here");
    }
}
