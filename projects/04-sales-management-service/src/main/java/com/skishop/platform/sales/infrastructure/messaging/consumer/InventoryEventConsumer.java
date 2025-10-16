package com.skishop.platform.sales.infrastructure.messaging.consumer;

import com.skishop.platform.sales.domain.event.InventoryReservedEvent;
import com.skishop.platform.sales.domain.event.inbound.*;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderLine;
import com.skishop.platform.sales.domain.model.OrderLineStatus;
import com.skishop.platform.sales.domain.model.OrderStatus;
import com.skishop.platform.sales.domain.service.OrderDomainService;
import com.skishop.platform.sales.infrastructure.metrics.OrderMetrics;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Consumes inventory events from Azure Service Bus.
 * Handles reservation lifecycle events per Spec §2.3.1.
 */
@Component
public class InventoryEventConsumer {
    
    private static final Logger log = LoggerFactory.getLogger(InventoryEventConsumer.class);
    
    private final OrderRepository orderRepository;
    private final OrderDomainService orderDomainService;
    private final OrderMetrics orderMetrics;
    
    public InventoryEventConsumer(OrderRepository orderRepository,
                                 OrderDomainService orderDomainService,
                                 OrderMetrics orderMetrics) {
        this.orderRepository = orderRepository;
        this.orderDomainService = orderDomainService;
        this.orderMetrics = orderMetrics;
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
    
    /**
     * Handle inventory stock confirmed event (Spec §2.3.1).
     * Marks line items as ALLOCATED and advances order state.
     */
    @Transactional
    public void handleInventoryStockConfirmed(InventoryStockConfirmedEvent event) {
        log.info("Processing InventoryStockConfirmed event for reservation: {}", event.reservationId());
        
        Optional<Order> orderOpt = findOrderByReservationId(event.reservationId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found for reservation: {}", event.reservationId());
            return;
        }
        
        Order order = orderOpt.get();
        OrderLine line = findLineByReservationId(order, event.reservationId());
        
        if (line != null) {
            orderDomainService.updateLineStatus(
                order, line, OrderLineStatus.ALLOCATED,
                "Inventory confirmed: " + event.confirmedQty() + " units"
            );
            orderRepository.save(order);
            log.info("Order {} line allocated: {} units", order.getId(), event.confirmedQty());
        }
    }
    
    /**
     * Handle inventory reservation expired event (Spec §2.3.1).
     * Flags order line as RESERVATION_FAILED and triggers compensation.
     */
    @Transactional
    public void handleInventoryReservationExpired(InventoryStockReservationExpiredEvent event) {
        log.warn("Processing InventoryReservationExpired event for reservation: {} - {}", 
            event.reservationId(), event.reason());
        
        Optional<Order> orderOpt = findOrderByReservationId(event.reservationId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found for reservation: {}", event.reservationId());
            return;
        }
        
        Order order = orderOpt.get();
        OrderLine line = findLineByReservationId(order, event.reservationId());
        
        if (line != null) {
            orderDomainService.updateLineStatus(
                order, line, OrderLineStatus.RESERVATION_FAILED,
                "Reservation expired: " + event.reason()
            );
            orderMetrics.recordInventoryReservationFailure();
            orderRepository.save(order);
            log.info("Order {} line reservation failed", order.getId());
        }
    }
    
    /**
     * Handle inventory stock released event (Spec §2.3.1).
     * Adjusts order, triggers alternate sourcing or cancellation.
     */
    @Transactional
    public void handleInventoryStockReleased(InventoryStockReleasedEvent event) {
        log.info("Processing InventoryStockReleased event for reservation: {} - {}", 
            event.reservationId(), event.reason());
        
        Optional<Order> orderOpt = findOrderByReservationId(event.reservationId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found for reservation: {}", event.reservationId());
            return;
        }
        
        Order order = orderOpt.get();
        OrderLine line = findLineByReservationId(order, event.reservationId());
        
        if (line != null) {
            orderDomainService.updateLineStatus(
                order, line, OrderLineStatus.PENDING,
                "Inventory released: " + event.reason()
            );
            orderRepository.save(order);
            log.info("Order {} inventory released: {} units", order.getId(), event.releasedQty());
        }
    }
    
    private Optional<Order> findOrderByReservationId(String reservationId) {
        return orderRepository.findAll().stream()
            .filter(order -> order.getLines().stream()
                .anyMatch(line -> reservationId.equals(line.getReservationId())))
            .findFirst();
    }
    
    private OrderLine findLineByReservationId(Order order, String reservationId) {
        return order.getLines().stream()
            .filter(line -> reservationId.equals(line.getReservationId()))
            .findFirst()
            .orElse(null);
    }
}
