package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessage;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.application.ContactBounceApplicationService;
import com.skishop.platform.usermanagement.application.ContactBounceApplicationService.ContactChannelBouncedMessage;
import com.skishop.platform.usermanagement.domain.model.ProfileContactChannel;
import java.time.OffsetDateTime;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class NotificationBounceMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(NotificationBounceMessageHandler.class);
    private static final String EXPECTED_TYPE = "Notification.ContactChannel.Bounced";

    private final ObjectMapper objectMapper;
    private final ContactBounceApplicationService bounceService;

    NotificationBounceMessageHandler(ObjectMapper objectMapper, ContactBounceApplicationService bounceService) {
        this.objectMapper = objectMapper;
        this.bounceService = bounceService;
    }

    void processMessage(ServiceBusReceivedMessageContext context) {
        ServiceBusReceivedMessage message = context.getMessage();
        try {
            JsonNode root = objectMapper.readTree(message.getBody().toBytes());
            String type = extractText(root, "type");
            if (type != null && !EXPECTED_TYPE.equalsIgnoreCase(type)) {
                log.debug("Skipping message with type {}", type);
                context.complete();
                return;
            }

            JsonNode dataNode = root.has("data") ? root.get("data") : root;
            String profileId = extractText(dataNode, "userId");
            if (profileId == null || profileId.isBlank()) {
                log.warn("Bounce message missing userId");
                context.abandon();
                return;
            }

            String channelValue = extractText(dataNode, "channel");
            if (channelValue == null || channelValue.isBlank()) {
                log.warn("Bounce message missing channel");
                context.abandon();
                return;
            }
            ProfileContactChannel channel = ProfileContactChannel.valueOf(channelValue.trim().toUpperCase(Locale.ROOT));

            String reason = extractText(dataNode, "reason");
            OffsetDateTime occurredAt = parseTimestamp(dataNode, "occurredAt");
            String source = extractText(dataNode, "source");
            String actor = extractText(dataNode, "actorId");
            String correlationId = extractText(root, "correlation_id");
            String traceId = extractText(root, "trace_id");
            if (correlationId == null) {
                correlationId = extractText(dataNode, "correlationId");
            }
            if (traceId == null) {
                traceId = extractText(dataNode, "traceId");
            }

            ContactChannelBouncedMessage command = new ContactChannelBouncedMessage(
                    profileId,
                    channel,
                    reason,
                    occurredAt,
                    source != null ? source : "notification-service",
                    actor != null ? actor : "notification-service",
                    correlationId,
                    traceId);
            bounceService.handleBounce(command);
            context.complete();
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid bounce message", ex);
            context.abandon();
        } catch (Exception ex) {
            log.error("Failed to process notification bounce message", ex);
            context.abandon();
        }
    }

    void processError(ServiceBusErrorContext context) {
        log.error("Error in notification bounce processor", context.getException());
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
}
