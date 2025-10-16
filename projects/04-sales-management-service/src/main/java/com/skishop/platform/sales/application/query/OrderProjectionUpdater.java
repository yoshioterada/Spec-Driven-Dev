package com.skishop.platform.sales.application.query;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OrderPayment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Updates read-optimized order projections in Redis and PostgreSQL.
 * Spec: §1.2, §3.1 - CQRS pattern with Redis caching (TTL 300 seconds).
 */
@Service
public class OrderProjectionUpdater {
    
    private static final Logger log = LoggerFactory.getLogger(OrderProjectionUpdater.class);
    private static final String KEY_PREFIX = "order:view:";
    private static final Duration TTL = Duration.ofSeconds(300);
    
    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;
    
    public OrderProjectionUpdater(
            RedisTemplate<String, String> redisTemplate,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Update the order projection in Redis.
     * Called after any order state change.
     */
    public void updateProjection(Order order) {
        try {
            OrderView view = buildOrderView(order);
            String key = KEY_PREFIX + order.getId();
            String json = objectMapper.writeValueAsString(view);
            
            redisTemplate.opsForValue().set(key, json, TTL);
            
            log.debug("Updated order projection in Redis for order: {}", order.getId());
            
        } catch (Exception e) {
            log.error("Failed to update order projection for order: {}", order.getId(), e);
            // Non-fatal - projection update failure shouldn't break the command flow
        }
    }
    
    /**
     * Get order view from Redis (query side).
     */
    public Optional<OrderView> getProjection(String orderId) {
        try {
            String key = KEY_PREFIX + orderId;
            String json = redisTemplate.opsForValue().get(key);
            
            if (json == null) {
                log.debug("Order projection not found in Redis: {}", orderId);
                return Optional.empty();
            }
            
            OrderView view = objectMapper.readValue(json, OrderView.class);
            return Optional.of(view);
            
        } catch (Exception e) {
            log.error("Failed to read order projection from Redis: {}", orderId, e);
            return Optional.empty();
        }
    }
    
    /**
     * Invalidate order projection (on delete or major changes).
     */
    public void invalidateProjection(String orderId) {
        String key = KEY_PREFIX + orderId;
        redisTemplate.delete(key);
        log.debug("Invalidated order projection for order: {}", orderId);
    }
    
    /**
     * Build OrderView from Order aggregate.
     */
    private OrderView buildOrderView(Order order) {
        // Build lines
        List<OrderView.LineView> lines = order.getLines().stream()
            .map(line -> new OrderView.LineView(
                line.getId(),
                line.getSku(),
                line.getQuantity(),
                line.getStatus().toString(),
                line.getUnitPrice().getValue(),
                line.getReservationId()
            ))
            .toList();
        
        // Build payment summary
        OrderView.PaymentSummary paymentSummary = buildPaymentSummary(order);
        
        // Build shipments (empty for now - would be populated from OrderShipment entities)
        List<OrderView.ShipmentView> shipments = Collections.emptyList();
        
        return new OrderView(
            order.getId(),
            order.getCustomerId(),
            order.getCartId(),
            order.getStatus().toString(),
            order.getGrandTotal().getValue(),
            order.getGrandTotal().getCurrency(),
            order.getCreatedAt(),
            order.getUpdatedAt(),
            lines,
            paymentSummary,
            shipments
        );
    }
    
    /**
     * Build payment summary from order payments.
     */
    private OrderView.PaymentSummary buildPaymentSummary(Order order) {
        if (order.getPayments().isEmpty()) {
            return new OrderView.PaymentSummary(
                "PENDING",
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null,
                null
            );
        }
        
        // Use the first payment (in reality, might need to aggregate multiple payments)
        OrderPayment payment = order.getPayments().get(0);
        
        return new OrderView.PaymentSummary(
            payment.getStatus().toString(),
            order.getAuthorizedAmount().getValue(),
            order.getCapturedAmount().getValue(),
            payment.getAuthorizedAt(),
            payment.getCapturedAt()
        );
    }
}
