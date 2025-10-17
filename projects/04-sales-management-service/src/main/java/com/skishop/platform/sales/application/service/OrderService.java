package com.skishop.platform.sales.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.application.dto.*;
import com.skishop.platform.sales.application.query.OrderProjectionUpdater;
import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.infrastructure.metrics.OrderMetrics;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import com.skishop.platform.sales.infrastructure.persistence.OutboxEventRepository;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class OrderService {
    
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    
    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final OrderMetrics orderMetrics;
    private final OrderProjectionUpdater projectionUpdater;
    
    public OrderService(OrderRepository orderRepository, 
                       OutboxEventRepository outboxEventRepository,
                       ObjectMapper objectMapper,
                       OrderMetrics orderMetrics,
                       OrderProjectionUpdater projectionUpdater) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.orderMetrics = orderMetrics;
        this.projectionUpdater = projectionUpdater;
    }
    
    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey) {
        Timer.Sample sample = orderMetrics.startCheckoutTimer();
        
        try {
            log.info("Creating order with idempotency key: {}", idempotencyKey);
        
        // Check for existing order with same cart ID for idempotency
        if (request.cartId() != null) {
            Optional<Order> existingOrder = orderRepository.findByCartId(request.cartId());
            if (existingOrder.isPresent()) {
                log.info("Order already exists for cart: {}", request.cartId());
                return mapToResponse(existingOrder.get());
            }
        }
        
        // Create order aggregate
        Money grandTotal = new Money(request.grandTotalCurrency(), request.grandTotalValue());
        Order order = new Order(request.customerId(), request.cartId(), grandTotal);
        
        // Add lines
        for (CreateOrderLineRequest lineRequest : request.lines()) {
            Money unitPrice = new Money(lineRequest.unitPriceCurrency(), lineRequest.unitPriceValue());
            Money discount = lineRequest.discountCurrency() != null && lineRequest.discountValue() != null
                ? new Money(lineRequest.discountCurrency(), lineRequest.discountValue())
                : null;
            
            OrderLine line = new OrderLine(lineRequest.sku(), lineRequest.quantity(), unitPrice, discount);
            if (lineRequest.reservationId() != null) {
                line.setReservationId(lineRequest.reservationId());
            }
            order.addLine(line);
        }
        
        // Add payment if provided
        if (request.paymentIntentId() != null) {
            OrderPayment payment = new OrderPayment(request.paymentIntentId(), grandTotal);
            order.addPayment(payment);
        }
        
        // Save order
        Order savedOrder = orderRepository.save(order);
        
        // Publish domain event via outbox
        publishOrderCreatedEvent(savedOrder);
        
        // Update read projection (CQRS)
        projectionUpdater.updateProjection(savedOrder);
        
        // Record metrics
        orderMetrics.recordOrderCreated();
        
        log.info("Order created successfully: {}", savedOrder.getId());
        return mapToResponse(savedOrder);
        } finally {
            orderMetrics.recordCheckoutLatency(sample);
        }
    }
    
    @Transactional(readOnly = true)
    public Optional<OrderResponse> getOrder(String orderId) {
        return orderRepository.findById(orderId)
            .map(this::mapToResponse);
    }
    
    public OrderResponse toOrderResponse(Order order) {
        return mapToResponse(order);
    }
    
    private void publishOrderCreatedEvent(Order order) {
        try {
            Map<String, Object> eventPayload = new HashMap<>();
            eventPayload.put("orderId", order.getId());
            eventPayload.put("customerId", order.getCustomerId());
            eventPayload.put("cartId", order.getCartId());
            eventPayload.put("status", order.getStatus().toString());
            eventPayload.put("grandTotal", Map.of(
                "currency", order.getGrandTotal().getCurrency(),
                "value", order.getGrandTotal().getValue()
            ));
            
            String payload = objectMapper.writeValueAsString(eventPayload);
            OutboxEvent event = new OutboxEvent(
                "Order.Order.Created",
                payload,
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString()
            );
            
            outboxEventRepository.save(event);
            log.debug("Outbox event created for order: {}", order.getId());
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize event payload", e);
            throw new RuntimeException("Failed to create outbox event", e);
        }
    }
    
    private OrderResponse mapToResponse(Order order) {
        MoneyDto grandTotal = new MoneyDto(
            order.getGrandTotal().getCurrency(),
            order.getGrandTotal().getValue()
        );
        
        MoneyDto authorizedAmount = new MoneyDto(
            order.getAuthorizedAmount().getCurrency(),
            order.getAuthorizedAmount().getValue()
        );
        
        MoneyDto capturedAmount = new MoneyDto(
            order.getCapturedAmount().getCurrency(),
            order.getCapturedAmount().getValue()
        );
        
        List<OrderLineDto> lines = order.getLines().stream()
            .map(line -> new OrderLineDto(
                line.getId(),
                line.getSku(),
                line.getReservationId(),
                line.getQuantity(),
                line.getStatus().toString(),
                new MoneyDto(line.getUnitPrice().getCurrency(), line.getUnitPrice().getValue()),
                new MoneyDto(line.getDiscount().getCurrency(), line.getDiscount().getValue())
            ))
            .collect(Collectors.toList());
        
        List<OrderPaymentDto> payments = order.getPayments().stream()
            .map(payment -> new OrderPaymentDto(
                payment.getId(),
                payment.getPaymentIntentId(),
                payment.getStatus().toString(),
                new MoneyDto(payment.getAmount().getCurrency(), payment.getAmount().getValue()),
                payment.getAuthorizedAt(),
                payment.getCapturedAt()
            ))
            .collect(Collectors.toList());
        
        return new OrderResponse(
            order.getId(),
            order.getCustomerId(),
            order.getCartId(),
            order.getStatus().toString(),
            grandTotal,
            authorizedAmount,
            capturedAmount,
            order.getCreatedAt(),
            order.getUpdatedAt(),
            order.getVersion(),
            lines,
            payments
        );
    }
}
