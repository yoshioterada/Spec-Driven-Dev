package com.skishop.platform.authentication.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.model.MfaMethod;
import com.skishop.platform.authentication.domain.model.OutboxEvent;
import com.skishop.platform.authentication.domain.repository.OutboxEventRepository;
import com.skishop.platform.authentication.domain.support.UlidGenerator;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxService {

    private static final String PRODUCER = "authentication-service";
    private static final String SESSION_ESTABLISHED = "Identity.User.SessionEstablished";
    private static final String SESSION_REVOKED = "Identity.User.SessionRevoked";
    private static final String MFA_STATUS_CHANGED = "Identity.MfaMethod.StatusChanged";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public OutboxService(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper) {
        this.outboxEventRepository = Objects.requireNonNull(outboxEventRepository,
                "outboxEventRepository must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Transactional
    public void enqueueSessionEstablished(AuthSession session) {
        Objects.requireNonNull(session, "session must not be null");
        enqueueEvent(SESSION_ESTABLISHED, buildSessionEstablishedPayload(session));
    }

    @Transactional
    public void enqueueSessionRevoked(AuthSession session, String reason) {
        Objects.requireNonNull(session, "session must not be null");
        enqueueEvent(SESSION_REVOKED, buildSessionRevokedPayload(session, reason));
    }

    @Transactional
    public void enqueueMfaStatusChanged(MfaMethod method) {
        Objects.requireNonNull(method, "method must not be null");
        enqueueEvent(MFA_STATUS_CHANGED, buildMfaStatusChangedPayload(method));
    }

    private void enqueueEvent(String eventType, Map<String, Object> data) {
        String eventId = UlidGenerator.nextUlid();
        Instant now = Instant.now();
        OutboxEvent event = new OutboxEvent();
        event.setId(eventId);
        event.setEventType(eventType);
        event.setOccurredAt(now);
        event.setCorrelationId(MDC.get("correlationId"));
        event.setTraceId(MDC.get("traceId"));
        event.setPayload(writePayload(eventId, eventType, now, data));
        outboxEventRepository.save(event);
    }

    private String writePayload(String eventId, String eventType, Instant occurredAt, Map<String, Object> data) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("id", eventId);
        envelope.put("type", eventType);
        envelope.put("occurred_at", occurredAt);
        envelope.put("producer", PRODUCER);
        envelope.put("schema_version", "1.0");
        envelope.put("correlation_id", MDC.get("correlationId"));
        envelope.put("trace_id", MDC.get("traceId"));
        envelope.put("data", data);
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
    }

    private Map<String, Object> buildSessionEstablishedPayload(AuthSession session) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("sessionId", session.getId());
        payload.put("userId", session.getUserId());
        payload.put("deviceHash", session.getDeviceHash());
        payload.put("issuedAt", session.getIssuedAt());
        payload.put("expiresAt", session.getExpiresAt());
        payload.put("scopes", session.getScopes());
        return payload;
    }

    private Map<String, Object> buildSessionRevokedPayload(AuthSession session, String reason) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("sessionId", session.getId());
        payload.put("userId", session.getUserId());
        payload.put("revokedAt", session.getRevokedAt());
        payload.put("reason", reason);
        return payload;
    }

    private Map<String, Object> buildMfaStatusChangedPayload(MfaMethod method) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("methodId", method.getId());
        payload.put("userId", method.getUserId());
        payload.put("type", method.getType().name());
        payload.put("status", method.getStatus().name());
        payload.put("secretVersion", method.getSecretVersion());
        payload.put("updatedAt", method.getUpdatedAt());
        return payload;
    }
}
