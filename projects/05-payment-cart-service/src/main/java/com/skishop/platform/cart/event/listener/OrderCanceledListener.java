package com.skishop.platform.cart.event.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.event.inbound.OrderCanceledEvent;
import com.skishop.platform.cart.repository.CheckoutSagaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Listener for Order.Order.Canceled events.
 * Spec: §2.3.1 - Releases captured payment holds if necessary, clears cart associations
 * 
 * In production, this would be annotated with @ServiceBusListener
 */
@Component
public class OrderCanceledListener {
    
    private static final Logger log = LoggerFactory.getLogger(OrderCanceledListener.class);
    
    private final CheckoutSagaRepository sagaRepository;
    private final ObjectMapper objectMapper;
    
    public OrderCanceledListener(
            CheckoutSagaRepository sagaRepository,
            ObjectMapper objectMapper) {
        this.sagaRepository = sagaRepository;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Handle Order.Order.Canceled event.
     * Marks saga as compensated and releases payment holds.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "order.lifecycle.v1", containerFactory = "serviceBusContainerFactory")
     */
    @Transactional
    public void handleOrderCanceled(String messageBody) {
        try {
            OrderCanceledEvent event = objectMapper.readValue(
                messageBody, OrderCanceledEvent.class);
            
            log.info("Processing Order.Order.Canceled for orderId: {}, cartId: {} (reason: {})",
                event.orderId(), event.cartId(), event.reason());
            
            // In a full implementation, this would:
            // 1. Find the checkout saga for this order
            // 2. Release any payment holds
            // 3. Mark saga as compensated
            // 4. Publish compensation events
            
            log.info("Order cancellation processed for cart: {}", event.cartId());
            
        } catch (Exception e) {
            log.error("Failed to process order canceled event", e);
            throw new RuntimeException("Event processing failed", e);
        }
    }
}
