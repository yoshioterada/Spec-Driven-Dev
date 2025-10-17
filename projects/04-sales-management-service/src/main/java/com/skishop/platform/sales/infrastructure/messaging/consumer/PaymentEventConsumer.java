package com.skishop.platform.sales.infrastructure.messaging.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.application.compensation.OrderCompensationService;
import com.skishop.platform.sales.domain.event.PaymentAuthorizedEvent;
import com.skishop.platform.sales.domain.event.inbound.PaymentCapturedEvent;
import com.skishop.platform.sales.domain.event.inbound.PaymentFailedEvent;
import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.domain.service.OrderDomainService;
import com.skishop.platform.sales.infrastructure.metrics.OrderMetrics;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Consumes payment events from Azure Service Bus.
 * Handles payment lifecycle events per Spec §2.3.1.
 */
@Component
public class PaymentEventConsumer {
    
    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);
    
    private final OrderRepository orderRepository;
    private final OrderDomainService orderDomainService;
    private final OrderMetrics orderMetrics;
    private final OrderCompensationService compensationService;
    private final ObjectMapper objectMapper;
    
    public PaymentEventConsumer(OrderRepository orderRepository,
                               OrderDomainService orderDomainService,
                               OrderMetrics orderMetrics,
                               OrderCompensationService compensationService,
                               ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.orderDomainService = orderDomainService;
        this.orderMetrics = orderMetrics;
        this.compensationService = compensationService;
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
    
    /**
     * Handle payment captured event (Spec §2.3.1).
     * Marks payment as CAPTURED and unlocks shipment release.
     */
    @Transactional
    public void handlePaymentCaptured(PaymentCapturedEvent event) {
        log.info("Processing PaymentCaptured event for payment intent: {}", event.paymentIntentId());
        
        Optional<Order> orderOpt = findOrderByPaymentIntentId(event.paymentIntentId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found for payment intent: {}", event.paymentIntentId());
            return;
        }
        
        Order order = orderOpt.get();
        OrderPayment payment = findPaymentByIntentId(order, event.paymentIntentId());
        
        if (payment != null) {
            payment.markCaptured(ZonedDateTime.now());
            
            // Use PAYMENT_CAPTURED status instead of COMPLETED to preserve saga flow
            // Order still needs inventory allocation and fulfillment (Spec §3.1, §3.2)
            orderDomainService.transitionOrderStatus(
                order,
                OrderStatus.PAYMENT_CAPTURED,
                "system",
                "Payment captured: " + event.capturedAmount() + " " + event.currency()
            );
            
            orderRepository.save(order);
            log.info("Order {} payment captured successfully", order.getId());
        }
    }
    
    /**
     * Handle payment failed event (Spec §2.3.1).
     * Moves order to PAYMENT_FAILED and requests inventory release.
     */
    @Transactional
    public void handlePaymentFailed(PaymentFailedEvent event) {
        log.warn("Processing PaymentFailed event for payment intent: {} - {}", 
            event.paymentIntentId(), event.reason());
        
        Optional<Order> orderOpt = findOrderByPaymentIntentId(event.paymentIntentId());
        if (orderOpt.isEmpty()) {
            log.warn("Order not found for payment intent: {}", event.paymentIntentId());
            return;
        }
        
        Order order = orderOpt.get();
        OrderPayment payment = findPaymentByIntentId(order, event.paymentIntentId());
        
        if (payment != null) {
            payment.updateStatus(PaymentStatus.FAILED);
            
            orderDomainService.transitionOrderStatus(
                order,
                OrderStatus.PAYMENT_FAILED,
                "system",
                "Payment failed: " + event.reason()
            );
            
            orderMetrics.recordPaymentFailure();
            orderRepository.save(order);
            
            // Trigger compensation workflow
            compensationService.compensatePaymentFailure(order);
            
            log.info("Order {} payment failed, compensation executed", order.getId());
        }
    }
    
    /**
     * Find order by payment intent ID using indexed query to avoid full table scan.
     */
    private Optional<Order> findOrderByPaymentIntentId(String paymentIntentId) {
        return orderRepository.findByPayments_PaymentIntentId(paymentIntentId);
    }
    
    private OrderPayment findPaymentByIntentId(Order order, String paymentIntentId) {
        return order.getPayments().stream()
            .filter(p -> paymentIntentId.equals(p.getPaymentIntentId()))
            .findFirst()
            .orElse(null);
    }
}
