package com.skishop.platform.cart.event;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.cart.domain.OutboxEvent;
import io.micrometer.tracing.Tracer;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.OffsetDateTime;

/**
 * Builder for creating event envelopes that comply with platform event contract.
 * Ensures all required fields are populated: producer, schema version, ULID event ID,
 * occurred_at, correlation/trace IDs.
 * 
 * Spec: §2.3.2 - Event envelope contract compliance
 */
@Component
public class EventEnvelopeBuilder {
    
    private static final String PRODUCER_ID = "payment-cart-service";
    private static final String DEFAULT_SCHEMA_VERSION = "1.0";
    private static final String CORRELATION_ID_ATTRIBUTE = "correlationId";
    
    private final Tracer tracer;
    
    public EventEnvelopeBuilder(Tracer tracer) {
        this.tracer = tracer;
    }
    
    /**
     * Creates a new OutboxEvent with all required envelope fields populated.
     * 
     * @param aggregateType The aggregate type (e.g., "Cart", "Payment")
     * @param aggregateId The aggregate ID (ULID format)
     * @param eventType The full event type (e.g., "Cart.Cart.Created")
     * @param payload The event payload as JSON string
     * @param correlationId Optional correlation ID for request tracking (null to auto-extract)
     * @return OutboxEvent with complete envelope
     */
    public OutboxEvent buildEvent(
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            String correlationId) {
        
        // Generate ULID for event ID
        String eventId = UlidCreator.getUlid().toString();
        
        // Use provided correlation ID or extract from request context
        String actualCorrelationId = correlationId != null ? correlationId : extractCorrelationId();
        
        // Extract trace ID from current tracing context if available
        String traceId = extractTraceId();
        
        // Create event with standard constructor
        OutboxEvent event = new OutboxEvent(
            eventId,
            aggregateType,
            aggregateId,
            eventType,
            payload,
            actualCorrelationId,
            traceId
        );
        
        // Producer and schema version are set in constructor
        // but can be overridden if needed
        event.setProducer(PRODUCER_ID);
        event.setSchemaVersion(DEFAULT_SCHEMA_VERSION);
        
        return event;
    }
    
    /**
     * Creates a new OutboxEvent with custom schema version.
     * Use this when the event payload structure differs from v1.0.
     */
    public OutboxEvent buildEvent(
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            String correlationId,
            String schemaVersion) {
        
        OutboxEvent event = buildEvent(aggregateType, aggregateId, eventType, payload, correlationId);
        event.setSchemaVersion(schemaVersion);
        return event;
    }
    
    /**
     * Extract trace ID from current OpenTelemetry context.
     */
    private String extractTraceId() {
        if (tracer != null && tracer.currentSpan() != null) {
            return tracer.currentSpan().context().traceId();
        }
        return null;
    }
    
    /**
     * Extract correlation ID from request context (set by TracingFilter).
     * Returns null if not in request context (e.g., background jobs).
     */
    private String extractCorrelationId() {
        try {
            ServletRequestAttributes attributes = 
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attributes != null) {
                Object correlationId = attributes.getRequest().getAttribute(CORRELATION_ID_ATTRIBUTE);
                if (correlationId != null) {
                    return correlationId.toString();
                }
            }
        } catch (Exception e) {
            // Not in a request context, return null
        }
        return null;
    }
}
