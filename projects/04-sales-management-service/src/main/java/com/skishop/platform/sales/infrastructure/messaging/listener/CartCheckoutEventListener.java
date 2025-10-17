package com.skishop.platform.sales.infrastructure.messaging.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.application.dto.CreateOrderLineRequest;
import com.skishop.platform.sales.application.dto.CreateOrderRequest;
import com.skishop.platform.sales.application.dto.OrderResponse;
import com.skishop.platform.sales.application.service.OrderService;
import com.skishop.platform.sales.domain.event.inbound.CartCheckedOutEvent;
import com.skishop.platform.sales.infrastructure.idempotency.IdempotencyRecord;
import com.skishop.platform.sales.infrastructure.idempotency.IdempotencyService;
import com.skishop.platform.sales.infrastructure.metrics.OrderMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Listens for Cart.Cart.CheckedOut events from Azure Service Bus.
 * Spec: §2.3.1 - Validates idempotency and initiates order saga.
 * 
 * In production, this would be annotated with @ServiceBusListener.
 * For now, it provides the handler logic that can be wired to Service Bus.
 */
@Component
public class CartCheckoutEventListener {
    
    private static final Logger log = LoggerFactory.getLogger(CartCheckoutEventListener.class);
    
    private final OrderService orderService;
    private final IdempotencyService idempotencyService;
    private final OrderMetrics orderMetrics;
    private final ObjectMapper objectMapper;
    
    public CartCheckoutEventListener(
            OrderService orderService,
            IdempotencyService idempotencyService,
            OrderMetrics orderMetrics,
            ObjectMapper objectMapper) {
        this.orderService = orderService;
        this.idempotencyService = idempotencyService;
        this.orderMetrics = orderMetrics;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Handles Cart.Cart.CheckedOut event.
     * Validates idempotency and creates order aggregate to start saga.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "cart.checkout.v1", containerFactory = "serviceBusContainerFactory")
     */
    @Transactional
    public void handleCartCheckedOut(CartCheckedOutEvent event) {
        long startTime = System.currentTimeMillis();
        
        log.info("Processing Cart.Cart.CheckedOut event for cart: {} customer: {}", 
            event.cartId(), event.customerId());
        
        try {
            // Generate idempotency key from cart ID
            String idempotencyKey = "cart-checkout-" + event.cartId();
            
            // Serialize event for idempotency checking
            String eventBody = objectMapper.writeValueAsString(event);
            
            // Check idempotency
            Optional<IdempotencyRecord> existing = idempotencyService.checkIdempotency(
                idempotencyKey, eventBody
            );
            
            if (existing.isPresent()) {
                log.info("Duplicate Cart.Cart.CheckedOut event detected for cart: {}", event.cartId());
                orderMetrics.recordIdempotencyDuplicate();
                return;
            }
            
            // Convert event to CreateOrderRequest
            CreateOrderRequest orderRequest = convertToOrderRequest(event);
            
            // Create order (this starts the saga)
            OrderResponse orderResponse = orderService.createOrder(orderRequest, idempotencyKey);
            
            // Store idempotency record
            String responseSnippet = objectMapper.writeValueAsString(orderResponse);
            idempotencyService.storeIdempotency(idempotencyKey, eventBody, responseSnippet);
            
            // Record event processing lag metric
            long lagMs = System.currentTimeMillis() - startTime;
            recordCheckoutEventLag(lagMs);
            
            log.info("Order {} created from cart checkout: {}", 
                orderResponse.id(), event.cartId());
            
        } catch (Exception e) {
            log.error("Failed to process Cart.Cart.CheckedOut event for cart: {}", 
                event.cartId(), e);
            throw new RuntimeException("Cart checkout event processing failed", e);
        }
    }
    
    /**
     * Convert CartCheckedOutEvent to CreateOrderRequest.
     */
    private CreateOrderRequest convertToOrderRequest(CartCheckedOutEvent event) {
        List<CreateOrderLineRequest> lines = event.lines().stream()
            .map(line -> new CreateOrderLineRequest(
                line.sku(),
                line.quantity(),
                event.currency(),
                line.unitPrice(),
                line.discount() != null ? event.currency() : null,
                line.discount(),
                line.reservationId()
            ))
            .toList();
        
        return new CreateOrderRequest(
            event.customerId(),
            event.cartId(),
            event.currency(),
            event.total(),
            lines,
            event.paymentIntentId()
        );
    }
    
    /**
     * Record checkout event processing lag metric.
     */
    private void recordCheckoutEventLag(long lagMs) {
        // This would be a histogram/timer metric in production
        log.debug("Cart checkout event processing lag: {}ms", lagMs);
        // Future: orderMetrics.recordCheckoutEventLag(lagMs);
    }
}
