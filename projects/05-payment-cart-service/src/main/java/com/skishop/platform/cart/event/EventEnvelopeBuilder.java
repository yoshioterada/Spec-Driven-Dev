package com.skishop.platform.cart.event;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.cart.domain.OutboxEvent;
import io.micrometer.tracing.Tracer;
import org.springframework.stereotype.Component;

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
     * @param correlationId Optional correlation ID for request tracking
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
        
        // Extract trace ID from current tracing context if available
        String traceId = extractTraceId();
        
        // Create event with standard constructor
        OutboxEvent event = new OutboxEvent(
            eventId,
            aggregateType,
            aggregateId,
            eventType,
            payload,
            correlationId,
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
}
