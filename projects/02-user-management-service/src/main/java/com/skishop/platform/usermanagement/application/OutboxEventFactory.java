package com.skishop.platform.usermanagement.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.domain.model.OutboxEvent;
import com.skishop.platform.usermanagement.security.EventSignatureService;
import com.skishop.platform.usermanagement.security.EventSignatureService.SignatureEnvelope;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class OutboxEventFactory {

    private static final String PRODUCER = "user-management-service";
    private static final String DEFAULT_SCHEMA_VERSION = "1.0";

    private final ObjectMapper objectMapper;
    private final EventSignatureService eventSignatureService;

    public OutboxEventFactory(ObjectMapper objectMapper, EventSignatureService eventSignatureService) {
        this.objectMapper = objectMapper;
        this.eventSignatureService = eventSignatureService;
    }

    public OutboxEvent createRoleEvent(
            String aggregateId,
            String eventType,
            Object data,
            OffsetDateTime occurredAt,
            String correlationId,
            String traceId) {
        return create("RoleAssignment", aggregateId, eventType, data, occurredAt, correlationId, traceId);
    }

    public OutboxEvent create(
            String aggregateType,
            String aggregateId,
            String eventType,
            Object data,
            OffsetDateTime occurredAt,
            String correlationId,
            String traceId) {
        String eventId = UlidCreator.getMonotonicUlid().toString();
        OffsetDateTime eventTime = occurredAt == null ? OffsetDateTime.now() : occurredAt;
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("id", eventId);
        envelope.put("type", eventType);
        envelope.put("occurred_at", eventTime.toString());
        envelope.put("producer", PRODUCER);
        envelope.put("schema_version", DEFAULT_SCHEMA_VERSION);
        if (correlationId != null && !correlationId.isBlank()) {
            envelope.put("correlation_id", correlationId);
        }
        if (traceId != null && !traceId.isBlank()) {
            envelope.put("trace_id", traceId);
        }
        envelope.set("data", objectMapper.valueToTree(data));

        try {
            String payload = objectMapper.writeValueAsString(envelope);
            SignatureEnvelope signature = eventSignatureService.sign(payload);
            Map<String, Object> metadataMap = new LinkedHashMap<>();
            metadataMap.put("topic", resolveTopic(eventType));
            metadataMap.put("schema_version", DEFAULT_SCHEMA_VERSION);
            metadataMap.put("event_id", eventId);
            metadataMap.put("signature_key_id", signature.keyId());
            String metadata = objectMapper.writeValueAsString(metadataMap);
            return new OutboxEvent(
                    eventId,
                    aggregateType,
                    aggregateId,
                    eventType,
                    payload,
                    metadata,
                    eventTime,
                    signature.signature(),
                    signature.keyId());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event", ex);
        }
    }

    private static String resolveTopic(String eventType) {
        if (eventType != null && eventType.startsWith("User.RoleAssignment")) {
            return "user.role.v1";
        }
        return "user.profile.v1";
    }
}
