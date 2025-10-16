package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity.Status;
import com.skishop.platform.inventory.infrastructure.persistence.repository.OutboxEventRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxEventDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxEventDispatcher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final InventoryEventPublisher inventoryEventPublisher;

    public OutboxEventDispatcher(
            OutboxEventRepository outboxEventRepository, InventoryEventPublisher inventoryEventPublisher) {
        this.outboxEventRepository = outboxEventRepository;
        this.inventoryEventPublisher = inventoryEventPublisher;
    }

    @Transactional
    public void dispatch(String eventId) {
        outboxEventRepository
                .findById(eventId)
                .ifPresent(event -> {
                    if (event.getStatus() == Status.DISPATCHED) {
                        return;
                    }
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    try {
                        inventoryEventPublisher.publish(event.getEventType(), event.getPayload(), event.getTraceId());
                        event.markDispatched(now);
                        log.debug("Dispatched outbox event {}", event.getId());
                    } catch (Exception ex) {
                        event.incrementRetry();
                        OffsetDateTime nextAvailable = computeNextAttempt(now, event.getRetryCount());
                        String message = truncate(ex.getMessage());
                        event.markFailed(now, message, nextAvailable);
                        log.warn("Failed to dispatch outbox event {}. Next attempt at {}", event.getId(), nextAvailable, ex);
                    }
                });
    }

    private OffsetDateTime computeNextAttempt(OffsetDateTime now, int attempt) {
        long delaySeconds = Math.min(600, (long) Math.pow(2, attempt) * 5);
        return now.plusSeconds(delaySeconds);
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 512 ? message : message.substring(0, 512);
    }
}
