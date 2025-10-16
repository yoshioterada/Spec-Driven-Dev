package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.OutboxEvent;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxEventDispatcher {

    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxEventDispatcher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxSendGateway sendGateway;
    private final AzureServiceBusProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxEventDispatcher(
            OutboxEventRepository outboxEventRepository,
            OutboxSendGateway sendGateway,
            AzureServiceBusProperties properties,
            ObjectMapper objectMapper,
            Clock clock) {
        this.outboxEventRepository = outboxEventRepository;
        this.sendGateway = sendGateway;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${azure.servicebus.publisher.poll-interval:PT5S}")
    public void scheduledDispatch() {
        if (!properties.getPublisher().isEnabled()) {
            return;
        }
        dispatchOnce();
    }

    public void dispatchOnce() {
        int batchSize = Math.max(1, properties.getPublisher().getBatchSize());
        List<OutboxEvent> claimed = claimBatch(batchSize);
        if (claimed.isEmpty()) {
            return;
        }

        LOGGER.debug("Dispatching {} outbox event(s)", claimed.size());
        for (OutboxEvent event : claimed) {
            try {
                String topic = resolveTopic(event);
                sendGateway.send(event, topic);
                markSuccess(event.getId());
            } catch (Exception ex) {
                LOGGER.error("Failed to publish outbox event {}", event.getId(), ex);
                markFailure(event.getId(), ex.getMessage());
            }
        }
    }

    @Transactional
    List<OutboxEvent> claimBatch(int limit) {
        List<OutboxEvent> events = new ArrayList<>(outboxEventRepository.lockPendingEvents(limit));
        events.forEach(OutboxEvent::markInProgress);
        return events;
    }

    @Transactional
    void markSuccess(String eventId) {
    outboxEventRepository
        .findByIdForUpdate(eventId)
        .ifPresentOrElse(
            event -> event.markSent(OffsetDateTime.now(clock)),
            () -> LOGGER.warn("Outbox event {} not found during success marking", eventId));
    }

    @Transactional
    void markFailure(String eventId, String errorMessage) {
        outboxEventRepository
                .findByIdForUpdate(eventId)
        .ifPresentOrElse(event -> {
                int currentRetry = event.getRetryCount();
                int maxRetries = Math.max(1, properties.getPublisher().getMaxRetries());
                if (currentRetry + 1 >= maxRetries) {
                event.markFailed(errorMessage, OffsetDateTime.now(clock));
                LOGGER.error(
                    "Outbox event {} moved to FAILED after {} attempts", eventId, currentRetry + 1);
                } else {
                event.markForRetry(errorMessage);
                LOGGER.warn(
                    "Outbox event {} scheduled for retry (attempt {} of {})",
                    eventId,
                    currentRetry + 1,
                    maxRetries);
                }
            }, () -> LOGGER.warn("Outbox event {} not found during failure handling", eventId));
    }

    private String resolveTopic(OutboxEvent event) {
        String metadata = event.getMetadata();
        if (metadata != null && !metadata.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(metadata);
                JsonNode topicNode = node.get("topic");
                if (topicNode != null && !topicNode.asText().isBlank()) {
                    return topicNode.asText();
                }
            } catch (Exception ex) {
                LOGGER.warn("Unable to parse outbox metadata for event {}", event.getId(), ex);
            }
        }
        String eventType = event.getEventType();
        if (eventType != null && eventType.toLowerCase(Locale.ROOT).contains("role")) {
            return properties.getTopics().getRole();
        }
        return properties.getTopics().getProfile();
    }
}
