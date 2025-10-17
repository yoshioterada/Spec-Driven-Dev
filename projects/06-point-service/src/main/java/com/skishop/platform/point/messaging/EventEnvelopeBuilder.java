package com.skishop.platform.point.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Builder for creating event envelopes with proper metadata stamping.
 * Ensures all events comply with the §4.1 Event Contract specification.
 */
@Component
public class EventEnvelopeBuilder {

    private static final String PRODUCER_NAME = "point-service";
    private static final String DEFAULT_SCHEMA_VERSION = "1.0";

    private final ObjectMapper objectMapper;
    private final Tracer tracer;

    public EventEnvelopeBuilder(ObjectMapper objectMapper, Tracer tracer) {
        this.objectMapper = objectMapper;
        this.tracer = tracer;
    }

    /**
     * Creates an event envelope with full metadata.
     *
     * @param eventType Event type (e.g., "Loyalty.Points.Accrued")
     * @param payload   Event payload
     * @return Event envelope with all required fields
     */
    public EventEnvelope buildEnvelope(String eventType, Map<String, Object> payload) {
        return buildEnvelope(eventType, payload, DEFAULT_SCHEMA_VERSION);
    }

    /**
     * Creates an event envelope with specified schema version.
     *
     * @param eventType     Event type
     * @param payload       Event payload
     * @param schemaVersion Schema version
     * @return Event envelope with all required fields
     */
    public EventEnvelope buildEnvelope(String eventType, Map<String, Object> payload, String schemaVersion) {
        String eventId = UlidCreator.getMonotonicUlid().toLowerCase();
        String correlationId = getCorrelationId();
        String traceId = getTraceId();
        OffsetDateTime occurredAt = OffsetDateTime.now();

        return new EventEnvelope(
                eventId,
                eventType,
                occurredAt,
                PRODUCER_NAME,
                schemaVersion,
                correlationId,
                traceId,
                payload
        );
    }

    /**
     * Serializes an event envelope to JSON string for outbox storage.
     *
     * @param envelope Event envelope
     * @return JSON string
     */
    public String serializeEnvelope(EventEnvelope envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize event envelope", e);
        }
    }

    /**
     * Retrieves correlation ID from MDC or generates a new one.
     */
    private String getCorrelationId() {
        String correlationId = MDC.get("correlationId");
        if (correlationId == null || correlationId.isEmpty()) {
            correlationId = UlidCreator.getMonotonicUlid().toLowerCase();
        }
        return correlationId;
    }

    /**
     * Retrieves trace ID from the current tracing context.
     */
    private String getTraceId() {
        try {
            if (tracer != null && tracer.currentSpan() != null) {
                return tracer.currentSpan().context().traceId();
            }
        } catch (Exception e) {
            // Tracer may not be available in all contexts
        }
        return UlidCreator.getMonotonicUlid().toLowerCase();
    }
}
