package com.skishop.platform.sales.infrastructure.messaging.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.domain.event.PaymentAuthorizedEvent;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderPayment;
import com.skishop.platform.sales.domain.model.OrderStatus;
import com.skishop.platform.sales.domain.service.OrderDomainService;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Consumes payment events from Azure Service Bus.
 * In Phase 2, this is a stub implementation.
 * Full Service Bus integration will be added when infrastructure is available.
 */
@Component
public class PaymentEventConsumer {
    
    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);
    
    private final OrderRepository orderRepository;
    private final OrderDomainService orderDomainService;
    private final ObjectMapper objectMapper;
    
    public PaymentEventConsumer(OrderRepository orderRepository,
                               OrderDomainService orderDomainService,
                               ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.orderDomainService = orderDomainService;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Process payment authorized event.
     * This would be annotated with @ServiceBusListener in production.
     */
    @Transactional
    public void handlePaymentAuthorized(PaymentAuthorizedEvent event) {
        log.info("Processing PaymentAuthorized event for order: {}", event.orderId());
        
        Optional<Order> orderOpt = orderRepository.findById(event.orderId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found: {}", event.orderId());
            return;
        }
        
        Order order = orderOpt.get();
        
        // Find the payment by intent ID
        Optional<OrderPayment> paymentOpt = order.getPayments().stream()
            .filter(p -> p.getPaymentIntentId().equals(event.paymentIntentId()))
            .findFirst();
        
        if (paymentOpt.isEmpty()) {
            log.warn("Payment not found for intent: {}", event.paymentIntentId());
            return;
        }
        
        OrderPayment payment = paymentOpt.get();
        
        // Authorize payment
        orderDomainService.authorizePayment(payment, event.expiresAt());
        
        // Transition order status
        orderDomainService.transitionOrderStatus(
            order,
            OrderStatus.PAYMENT_AUTHORIZED,
            "system",
            "Payment authorized via " + event.paymentIntentId()
        );
        
        orderRepository.save(order);
        
        log.info("Order {} payment authorized successfully", order.getId());
    }
}
