package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessage;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.application.SessionActivityApplicationService;
import com.skishop.platform.usermanagement.application.SessionActivityApplicationService.AuthenticationFailureEvent;
import com.skishop.platform.usermanagement.application.SessionActivityApplicationService.SessionEstablishedEvent;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class SessionActivityMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(SessionActivityMessageHandler.class);
    private static final String EVENT_SESSION_ESTABLISHED = "Identity.User.SessionEstablished";
    private static final String EVENT_AUTHENTICATION_FAILED = "Identity.User.AuthenticationFailed";

    private final ObjectMapper objectMapper;
    private final SessionActivityApplicationService sessionActivityService;

    SessionActivityMessageHandler(ObjectMapper objectMapper, SessionActivityApplicationService sessionActivityService) {
        this.objectMapper = objectMapper;
        this.sessionActivityService = sessionActivityService;
    }

    void processMessage(ServiceBusReceivedMessageContext context) {
        ServiceBusReceivedMessage message = context.getMessage();
        try {
            JsonNode root = objectMapper.readTree(message.getBody().toBytes());
            String type = extractText(root, "type");
            if (type == null) {
                log.warn("Session activity message missing type");
                context.abandon();
                return;
            }

            if (EVENT_SESSION_ESTABLISHED.equals(type)) {
                handleSessionEstablished(context, root);
            } else if (EVENT_AUTHENTICATION_FAILED.equals(type)) {
                handleAuthenticationFailed(context, root);
            } else {
                log.debug("Ignoring unsupported session activity event type {}", type);
                context.complete();
            }
        } catch (Exception ex) {
            log.error("Failed to process session activity message", ex);
            context.abandon();
        }
    }

    void processError(ServiceBusErrorContext context) {
        log.error("Error in session activity processor", context.getException());
    }

    private void handleSessionEstablished(ServiceBusReceivedMessageContext context, JsonNode root) {
        JsonNode dataNode = extractDataNode(root);
        String userId = extractText(dataNode, "userId");
        String sessionId = extractText(dataNode, "sessionId");
        OffsetDateTime issuedAt = parseTimestamp(dataNode, "issuedAt");
        String deviceHash = extractText(dataNode, "deviceHash");
        OffsetDateTime occurredAt = parseTimestamp(root, "occurred_at");
        if (occurredAt == null) {
            occurredAt = parseTimestamp(dataNode, "occurredAt");
        }
        if (!validateRequired(userId, "userId", context)) {
            return;
        }
        if (!validateRequired(sessionId, "sessionId", context)) {
            return;
        }
        if (!validateRequiredOffset(issuedAt, "issuedAt", context)) {
            return;
        }

        SessionEstablishedEvent event = new SessionEstablishedEvent(
                userId,
                sessionId,
                issuedAt,
                deviceHash,
                extractCorrelationId(root, dataNode),
                extractTraceId(root, dataNode),
                occurredAt);
        sessionActivityService.handleSessionEstablished(event);
        context.complete();
    }

    private void handleAuthenticationFailed(ServiceBusReceivedMessageContext context, JsonNode root) {
        JsonNode dataNode = extractDataNode(root);
        String userId = extractText(dataNode, "userId");
        OffsetDateTime occurredAt = parseTimestamp(dataNode, "occurredAt");
        if (occurredAt == null) {
            occurredAt = parseTimestamp(root, "occurred_at");
        }
        if (!validateRequired(userId, "userId", context)) {
            return;
        }
        if (!validateRequiredOffset(occurredAt, "occurredAt", context)) {
            return;
        }
        AuthenticationFailureEvent event = new AuthenticationFailureEvent(
                userId,
                extractText(dataNode, "reason"),
                occurredAt,
                extractCorrelationId(root, dataNode),
                extractTraceId(root, dataNode));
        sessionActivityService.handleAuthenticationFailure(event);
        context.complete();
    }

    private JsonNode extractDataNode(JsonNode root) {
        return root.has("data") && !root.get("data").isNull() ? root.get("data") : root;
    }

    private boolean validateRequired(String value, String fieldName, ServiceBusReceivedMessageContext context) {
        if (value == null || value.isBlank()) {
            log.warn("Session activity message missing {}", fieldName);
            context.abandon();
            return false;
        }
        return true;
    }

    private boolean validateRequiredOffset(OffsetDateTime value, String fieldName, ServiceBusReceivedMessageContext context) {
        if (value == null) {
            log.warn("Session activity message missing {}", fieldName);
            context.abandon();
            return false;
        }
        return true;
    }

    private String extractText(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        return node.get(field).asText();
    }

    private OffsetDateTime parseTimestamp(JsonNode node, String field) {
        String value = extractText(node, field);
        if (value == null || value.isBlank()) {
            return null;
        }
        return OffsetDateTime.parse(value);
    }

    private String extractCorrelationId(JsonNode root, JsonNode dataNode) {
        String correlationId = extractText(root, "correlation_id");
        if (correlationId == null) {
            correlationId = extractText(root, "correlationId");
        }
        if (correlationId == null && dataNode != null) {
            correlationId = extractText(dataNode, "correlationId");
        }
        return correlationId;
    }

    private String extractTraceId(JsonNode root, JsonNode dataNode) {
        String traceId = extractText(root, "trace_id");
        if (traceId == null) {
            traceId = extractText(root, "traceId");
        }
        if (traceId == null && dataNode != null) {
            traceId = extractText(dataNode, "traceId");
        }
        return traceId;
    }
}
