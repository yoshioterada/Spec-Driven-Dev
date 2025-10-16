package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.OutboxEventRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);

    private final OutboxEventFactory outboxEventFactory;
    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventDispatcher outboxEventDispatcher;

    public OutboxService(
            OutboxEventFactory outboxEventFactory,
            OutboxEventRepository outboxEventRepository,
            OutboxEventDispatcher outboxEventDispatcher) {
        this.outboxEventFactory = outboxEventFactory;
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventDispatcher = outboxEventDispatcher;
    }

    public OutboxEventEntity enqueue(
            String aggregateType,
            String aggregateId,
            String eventType,
            Object payload,
            String correlationId,
            String traceId) {
        OutboxEventEntity entity = outboxEventFactory.create(
                aggregateType, aggregateId, eventType, payload, correlationId, traceId);
        OutboxEventEntity saved = outboxEventRepository.save(entity);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        outboxEventDispatcher.dispatch(saved.getId());
                    } catch (Exception ex) {
                        log.warn("Outbox dispatch failed for event {}", saved.getId(), ex);
                    }
                }
            });
        } else {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            try {
                outboxEventDispatcher.dispatch(saved.getId());
            } catch (Exception ex) {
                log.warn("Outbox dispatch failed outside transaction for event {}", saved.getId(), ex);
                saved.markFailed(now, ex.getMessage(), now.plusSeconds(30));
                saved.incrementRetry();
                outboxEventRepository.save(saved);
            }
        }
        return saved;
    }
}
