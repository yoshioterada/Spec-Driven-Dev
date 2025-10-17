package com.skishop.platform.point.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.point.domain.model.*;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.PointsExpirationRepository;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import com.skishop.platform.point.domain.service.LedgerDomainService;
import com.skishop.platform.point.messaging.EventEnvelope;
import com.skishop.platform.point.messaging.EventEnvelopeBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ExpirationService {

    private static final Logger logger = LoggerFactory.getLogger(ExpirationService.class);
    private static final int NOTIFICATION_DAYS_BEFORE = 30; // Notify 30 days before expiration

    private final PointsExpirationRepository expirationRepository;
    private final PointsBalanceRepository balanceRepository;
    private final PointsJournalRepository journalRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final EventEnvelopeBuilder envelopeBuilder;
    private final LedgerDomainService ledgerDomainService;

    public ExpirationService(
            PointsExpirationRepository expirationRepository,
            PointsBalanceRepository balanceRepository,
            PointsJournalRepository journalRepository,
            OutboxEventRepository outboxRepository,
            ObjectMapper objectMapper,
            EventEnvelopeBuilder envelopeBuilder,
            LedgerDomainService ledgerDomainService) {
        this.expirationRepository = expirationRepository;
        this.balanceRepository = balanceRepository;
        this.journalRepository = journalRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.envelopeBuilder = envelopeBuilder;
        this.ledgerDomainService = ledgerDomainService;
    }

    @Transactional
    public void scheduleExpiration(String customerId, String journalId, Long points, OffsetDateTime expiresAt) {
        String expirationId = UlidCreator.getMonotonicUlid().toLowerCase();
        PointsExpiration expiration = new PointsExpiration(expirationId, customerId, journalId, points, expiresAt);
        expirationRepository.save(expiration);
        logger.debug("Scheduled expiration {} for customer {} ({} points at {})", 
                expirationId, customerId, points, expiresAt);
    }

    @Scheduled(cron = "${loyalty.expiration.notification-cron:0 0 9 * * ?}") // Daily at 9 AM
    @Transactional
    public void notifyUpcomingExpirations() {
        OffsetDateTime notificationDate = OffsetDateTime.now().plusDays(NOTIFICATION_DAYS_BEFORE);
        OffsetDateTime startWindow = OffsetDateTime.now().plusDays(NOTIFICATION_DAYS_BEFORE - 1);

        List<PointsExpiration> expiringPoints = expirationRepository.findPointsExpiringBetween(
                ExpirationStatus.PENDING, startWindow, notificationDate);

        logger.info("Found {} expiring point entries requiring notification", expiringPoints.size());

        for (PointsExpiration expiration : expiringPoints) {
            if (expiration.getNotifiedAt() == null) {
                expiration.markNotified();
                expirationRepository.save(expiration);
                createExpirationNotificationEvent(expiration);
            }
        }
    }

    @Scheduled(cron = "${loyalty.expiration.processing-cron:0 0 1 * * ?}") // Daily at 1 AM
    @Transactional
    public void processExpiredPoints() {
        OffsetDateTime now = OffsetDateTime.now();
        List<PointsExpiration> expiredPoints = expirationRepository.findExpiringPoints(ExpirationStatus.PENDING, now);

        logger.info("Processing {} expired point entries", expiredPoints.size());

        int processed = 0;
        for (PointsExpiration expiration : expiredPoints) {
            try {
                expirePoints(expiration);
                processed++;
            } catch (Exception e) {
                logger.error("Failed to expire points for expiration {}", expiration.getId(), e);
            }
        }

        logger.info("Successfully processed {} of {} expired point entries", processed, expiredPoints.size());
    }

    @Transactional
    public void expirePoints(PointsExpiration expiration) {
        String customerId = expiration.getCustomerId();

        // Lock and get balance
        PointsBalance balance = balanceRepository.findByCustomerIdForUpdate(customerId)
                .orElseThrow(() -> new IllegalStateException("Customer balance not found"));

        // Check if customer still has enough points
        if (balance.getAvailablePoints() >= expiration.getPoints()) {
            // Deduct expired points
            balance.deductPoints(expiration.getPoints());
            balanceRepository.save(balance);

            // Create expiration journal entry with checksum chaining
            PointsJournal journal = ledgerDomainService.createJournalWithChecksum(
                    customerId,
                    JournalType.EXPIRATION,
                    expiration.getPoints(),
                    expiration.getJournalId(),
                    "Points expired",
                    "system"
            );
            journalRepository.save(journal);

            // Mark expiration as processed
            expiration.markExpired();
            expirationRepository.save(expiration);

            // Create expiration event
            createExpirationEvent(customerId, expiration.getPoints(), balance.getAvailablePoints());

            logger.info("Expired {} points for customer {}, new balance: {}", 
                    expiration.getPoints(), customerId, balance.getAvailablePoints());
        } else {
            // Customer doesn't have enough points (already used)
            expiration.markUsed();
            expirationRepository.save(expiration);
            logger.debug("Points already used for expiration {}", expiration.getId());
        }
    }

    private void createExpirationNotificationEvent(PointsExpiration expiration) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("customerId", expiration.getCustomerId());
            payload.put("pointsExpiring", expiration.getPoints());
            payload.put("expirationDate", expiration.getExpiresAt().toString());
            payload.put("channelHints", List.of("email", "push"));

            EventEnvelope envelope = envelopeBuilder.buildEnvelope("Loyalty.Points.AlertIssued", payload);
            String envelopeJson = envelopeBuilder.serializeEnvelope(envelope);
            
            OutboxEvent event = new OutboxEvent(
                envelope.getId(),
                envelope.getType(),
                envelopeJson,
                envelope.getCorrelationId(),
                envelope.getTraceId(),
                envelope.getProducer(),
                envelope.getSchemaVersion()
            );
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create expiration notification event", e);
        }
    }

    private void createExpirationEvent(String customerId, Long points, Long newBalance) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("customerId", customerId);
            payload.put("expiredPoints", points);
            payload.put("balance", newBalance);
            payload.put("expirationBatchId", UlidCreator.getMonotonicUlid().toLowerCase());

            EventEnvelope envelope = envelopeBuilder.buildEnvelope("Loyalty.Points.Expired", payload);
            String envelopeJson = envelopeBuilder.serializeEnvelope(envelope);
            
            OutboxEvent event = new OutboxEvent(
                envelope.getId(),
                envelope.getType(),
                envelopeJson,
                envelope.getCorrelationId(),
                envelope.getTraceId(),
                envelope.getProducer(),
                envelope.getSchemaVersion()
            );
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create expiration event", e);
            throw new RuntimeException("Failed to create expiration event", e);
        }
    }
}
