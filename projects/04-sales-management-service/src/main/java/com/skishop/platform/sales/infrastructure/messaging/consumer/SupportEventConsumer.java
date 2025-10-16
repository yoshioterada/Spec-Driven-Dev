package com.skishop.platform.sales.infrastructure.messaging.consumer;

import com.skishop.platform.sales.domain.event.RMACreatedEvent;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderHistory;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Consumes support events from Azure Service Bus.
 * In Phase 3, this is a stub implementation.
 * Full Service Bus integration will be added when infrastructure is available.
 */
@Component
public class SupportEventConsumer {
    
    private static final Logger log = LoggerFactory.getLogger(SupportEventConsumer.class);
    
    private final OrderRepository orderRepository;
    private final OrderHistoryRepository orderHistoryRepository;
    
    public SupportEventConsumer(OrderRepository orderRepository,
                               OrderHistoryRepository orderHistoryRepository) {
        this.orderRepository = orderRepository;
        this.orderHistoryRepository = orderHistoryRepository;
    }
    
    /**
     * Process RMA created event.
     * This would be annotated with @ServiceBusListener in production.
     */
    @Transactional
    public void handleRMACreated(RMACreatedEvent event) {
        log.info("Processing RMACreated event for order: {}, RMA: {}", event.orderId(), event.rmaId());
        
        Optional<Order> orderOpt = orderRepository.findById(event.orderId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found: {}", event.orderId());
            return;
        }
        
        Order order = orderOpt.get();
        
        // Record RMA in history
        OrderHistory history = new OrderHistory(
            order.getId(),
            "RMACreated",
            null,
            "RETURN_PENDING",
            "system"
        );
        history.setReason(event.reason());
        history.addMetadata("rmaId", event.rmaId());
        history.addMetadata("lineItemCount", event.lineItemIds().size());
        orderHistoryRepository.save(history);
        
        log.info("RMA {} recorded for order {}", event.rmaId(), event.orderId());
    }
}
