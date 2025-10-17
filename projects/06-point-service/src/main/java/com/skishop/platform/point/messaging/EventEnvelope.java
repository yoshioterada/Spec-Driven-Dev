package com.skishop.platform.point.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Standard event envelope that wraps all domain events with required metadata.
 * Complies with §4.1 Event Contract requirements.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EventEnvelope {

    @JsonProperty("id")
    private String id;

    @JsonProperty("type")
    private String type;

    @JsonProperty("occurred_at")
    private OffsetDateTime occurredAt;

    @JsonProperty("producer")
    private String producer;

    @JsonProperty("schema_version")
    private String schemaVersion;

    @JsonProperty("correlation_id")
    private String correlationId;

    @JsonProperty("trace_id")
    private String traceId;

    @JsonProperty("payload")
    private Map<String, Object> payload;

    public EventEnvelope() {
    }

    public EventEnvelope(String id, String type, OffsetDateTime occurredAt, String producer,
                         String schemaVersion, String correlationId, String traceId,
                         Map<String, Object> payload) {
        this.id = id;
        this.type = type;
        this.occurredAt = occurredAt;
        this.producer = producer;
        this.schemaVersion = schemaVersion;
        this.correlationId = correlationId;
        this.traceId = traceId;
        this.payload = payload;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(OffsetDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getProducer() {
        return producer;
    }

    public void setProducer(String producer) {
        this.producer = producer;
    }

    public String getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(String schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload;
    }
}
