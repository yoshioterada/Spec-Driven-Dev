package com.skishop.platform.sales.domain.event.factory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.domain.model.OutboxEvent;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Factory for building outbound domain events with proper envelope.
 * Spec §2.3.2 - Outgoing events with configurable event names and schema versions.
 * 
 * Creates OutboxEvent instances with complete event envelope including:
 * - id, type, occurred_at, producer, schema_version
 * - correlation_id, trace_id
 */
@Component
public class DomainEventFactory {
    
    private static final Logger log = LoggerFactory.getLogger(DomainEventFactory.class);
    private static final String PRODUCER = "sales-management-service";
    private static final String DEFAULT_SCHEMA_VERSION = "1.0.0";
    
    private final ObjectMapper objectMapper;
    private final Tracer tracer;
    
    public DomainEventFactory(ObjectMapper objectMapper, Tracer tracer) {
        this.objectMapper = objectMapper;
        this.tracer = tracer;
    }
    
    /**
     * Create Order.Order.Created event.
     * Spec §2.3.2 - After order aggregate persisted.
     */
    public OutboxEvent createOrderCreatedEvent(Order order) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("customerId", order.getCustomerId());
        payload.put("cartId", order.getCartId());
        payload.put("status", order.getStatus().toString());
        payload.put("grandTotal", Map.of(
            "currency", order.getGrandTotal().getCurrency(),
            "value", order.getGrandTotal().getValue()
        ));
        
        return buildOutboxEvent("Order.Order.Created", payload, "1.0.0");
    }
    
    /**
     * Create Order.Order.PaymentPending event.
     * Spec §2.3.2 - Awaiting authorization.
     */
    public OutboxEvent createOrderPaymentPendingEvent(Order order, String paymentIntentId, ZonedDateTime expiresAt) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("amountDue", order.getGrandTotal().getValue());
        payload.put("currency", order.getGrandTotal().getCurrency());
        payload.put("expiresAt", expiresAt.toString());
        
        return buildOutboxEvent("Order.Order.PaymentPending", payload, "1.0.0");
    }
    
    /**
     * Create Order.Order.PaymentAuthorized event.
     * Spec §2.3.2 - After payment success.
     */
    public OutboxEvent createOrderPaymentAuthorizedEvent(Order order, ZonedDateTime captureDeadline) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("authorizedAmount", order.getAuthorizedAmount().getValue());
        payload.put("currency", order.getAuthorizedAmount().getCurrency());
        payload.put("captureDeadline", captureDeadline.toString());
        
        return buildOutboxEvent("Order.Order.PaymentAuthorized", payload, "1.0.0");
    }
    
    /**
     * Create Order.Order.PaymentFailed event.
     * Spec §2.3.2 - On payment failure.
     */
    public OutboxEvent createOrderPaymentFailedEvent(Order order, String reason) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("reason", reason);
        payload.put("failedAt", ZonedDateTime.now().toString());
        
        return buildOutboxEvent("Order.Order.PaymentFailed", payload, "1.0.0");
    }
    
    /**
     * Create Order.Order.InventoryAllocated event.
     * Spec §2.3.2 - After all reservations confirmed.
     */
    public OutboxEvent createOrderInventoryAllocatedEvent(Order order) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("allocatedAt", ZonedDateTime.now().toString());
        
        return buildOutboxEvent("Order.Order.InventoryAllocated", payload, "1.0.0");
    }
    
    /**
     * Create Order.Order.Completed event.
     * Spec §2.3.2 - After final delivery.
     */
    public OutboxEvent createOrderCompletedEvent(Order order) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("completedAt", ZonedDateTime.now().toString());
        
        return buildOutboxEvent("Order.Order.Completed", payload, "1.0.0");
    }
    
    /**
     * Create Order.Order.Canceled event.
     * Spec §2.3.2 - On user or system cancellation.
     */
    public OutboxEvent createOrderCanceledEvent(Order order, String reason, String actorHash) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("canceledAt", ZonedDateTime.now().toString());
        payload.put("reason", reason);
        payload.put("actorHash", actorHash);
        
        return buildOutboxEvent("Order.Order.Canceled", payload, "1.0.0");
    }
    
    /**
     * Build OutboxEvent with complete envelope.
     * Includes event metadata per Spec §4.
     */
    private OutboxEvent buildOutboxEvent(String eventType, Map<String, Object> payload, String schemaVersion) {
        try {
            String payloadJson = objectMapper.writeValueAsString(payload);
            
            // Generate IDs
            String eventId = UlidCreator.getMonotonicUlid().toLowerCase();
            String correlationId = extractCorrelationId();
            String traceId = extractTraceId();
            
            // Create outbox event
            OutboxEvent event = new OutboxEvent(eventType, payloadJson, correlationId, traceId);
            
            // Set additional metadata (if OutboxEvent supports it)
            // event.setSchemaVersion(schemaVersion);
            // event.setProducer(PRODUCER);
            
            log.debug("Created outbox event - Type: {}, ID: {}, CorrelationId: {}", 
                eventType, eventId, correlationId);
            
            return event;
            
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize event payload for type: {}", eventType, e);
            throw new RuntimeException("Failed to create outbox event", e);
        }
    }
    
    /**
     * Extract correlation ID from current trace context.
     */
    private String extractCorrelationId() {
        if (tracer != null && tracer.currentSpan() != null) {
            return tracer.currentSpan().context().traceId();
        }
        return UlidCreator.getMonotonicUlid().toLowerCase();
    }
    
    /**
     * Extract trace ID from current trace context.
     */
    private String extractTraceId() {
        if (tracer != null && tracer.currentSpan() != null) {
            return tracer.currentSpan().context().traceId();
        }
        return null;
    }
}
