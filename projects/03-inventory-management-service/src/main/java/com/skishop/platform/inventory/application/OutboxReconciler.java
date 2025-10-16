package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity.Status;
import com.skishop.platform.inventory.infrastructure.persistence.repository.OutboxEventRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxReconciler {

    private static final Logger log = LoggerFactory.getLogger(OutboxReconciler.class);

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventDispatcher outboxEventDispatcher;

    public OutboxReconciler(
            OutboxEventRepository outboxEventRepository, OutboxEventDispatcher outboxEventDispatcher) {
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventDispatcher = outboxEventDispatcher;
    }

    @Scheduled(fixedDelayString = "PT15S")
    @Transactional
    public void replayPendingEvents() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EnumSet<Status> statuses = EnumSet.of(Status.PENDING, Status.FAILED);
        statuses.forEach(status -> {
            List<com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity> events =
                    outboxEventRepository
                    .findTop20ByStatusAndAvailableAtLessThanEqualOrderByCreatedAtAsc(status, now);
            if (!events.isEmpty()) {
                log.debug("Replaying {} outbox events with status {}", events.size(), status);
            }
            events.forEach(event -> outboxEventDispatcher.dispatch(event.getId()));
        });
    }
}
