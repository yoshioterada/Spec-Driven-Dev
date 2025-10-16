package com.skishop.platform.inventory.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity.Status;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

@Component
public class OutboxEventFactory {

    private static final String PRODUCER = "inventory-management-service";
    private static final String SCHEMA_VERSION = "1";

    private final ObjectMapper objectMapper;

    public OutboxEventFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public OutboxEventEntity create(
            String aggregateType,
            String aggregateId,
            String eventType,
            Object payload,
            String correlationId,
            String traceId) {
        String eventId = UlidCreator.getUlid().toString();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String serializedPayload = serialize(new EventEnvelope(
                eventId, eventType, now, PRODUCER, SCHEMA_VERSION, correlationId, traceId, payload));
        return new OutboxEventEntity(
                eventId,
                aggregateType,
                aggregateId,
                eventType,
                serializedPayload,
                correlationId,
                traceId,
                Status.PENDING,
                0,
                now,
                now,
                now,
                null,
                null);
    }

    private String serialize(EventEnvelope envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to serialize outbox event envelope", e);
        }
    }

    private record EventEnvelope(
            String id,
            String type,
            OffsetDateTime occurredAt,
            String producer,
            String schemaVersion,
            String correlationId,
            String traceId,
            Object data) {}
}
