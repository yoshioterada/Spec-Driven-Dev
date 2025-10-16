package com.skishop.platform.sales.infrastructure.messaging.consumer;

import com.skishop.platform.sales.domain.event.InventoryReservedEvent;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderLine;
import com.skishop.platform.sales.domain.model.OrderLineStatus;
import com.skishop.platform.sales.domain.service.OrderDomainService;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Consumes inventory events from Azure Service Bus.
 * In Phase 2, this is a stub implementation.
 * Full Service Bus integration will be added when infrastructure is available.
 */
@Component
public class InventoryEventConsumer {
    
    private static final Logger log = LoggerFactory.getLogger(InventoryEventConsumer.class);
    
    private final OrderRepository orderRepository;
    private final OrderDomainService orderDomainService;
    
    public InventoryEventConsumer(OrderRepository orderRepository,
                                 OrderDomainService orderDomainService) {
        this.orderRepository = orderRepository;
        this.orderDomainService = orderDomainService;
    }
    
    /**
     * Process inventory reserved event.
     * This would be annotated with @ServiceBusListener in production.
     */
    @Transactional
    public void handleInventoryReserved(InventoryReservedEvent event) {
        log.info("Processing InventoryReserved event for order: {}", event.orderId());
        
        Optional<Order> orderOpt = orderRepository.findById(event.orderId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found: {}", event.orderId());
            return;
        }
        
        Order order = orderOpt.get();
        
        // Find the line by reservation ID
        Optional<OrderLine> lineOpt = order.getLines().stream()
            .filter(line -> event.reservationId().equals(line.getReservationId()))
            .findFirst();
        
        if (lineOpt.isEmpty()) {
            log.warn("Order line not found for reservation: {}", event.reservationId());
            return;
        }
        
        OrderLine line = lineOpt.get();
        
        // Update line status to RESERVED
        orderDomainService.updateLineStatus(
            order,
            line,
            OrderLineStatus.RESERVED,
            "Inventory reserved: " + event.reservedQty() + " units"
        );
        
        orderRepository.save(order);
        
        log.info("Order {} line reserved: {} units of {}", 
                 order.getId(), event.reservedQty(), event.sku());
    }
}
