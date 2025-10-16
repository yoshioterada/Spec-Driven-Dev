package com.skishop.platform.point.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.point.domain.model.*;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.PointsExpirationRepository;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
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

    public ExpirationService(
            PointsExpirationRepository expirationRepository,
            PointsBalanceRepository balanceRepository,
            PointsJournalRepository journalRepository,
            OutboxEventRepository outboxRepository,
            ObjectMapper objectMapper) {
        this.expirationRepository = expirationRepository;
        this.balanceRepository = balanceRepository;
        this.journalRepository = journalRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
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

            // Create expiration journal entry
            String journalId = UlidCreator.getMonotonicUlid().toLowerCase();
            PointsJournal journal = new PointsJournal(
                    journalId,
                    customerId,
                    JournalType.EXPIRATION,
                    expiration.getPoints(),
                    expiration.getJournalId(),
                    "Points expired"
            );
            journal.setPerformedBy("system");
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
            String eventId = UlidCreator.getMonotonicUlid().toLowerCase();
            Map<String, Object> payload = new HashMap<>();
            payload.put("customerId", expiration.getCustomerId());
            payload.put("points", expiration.getPoints());
            payload.put("expiresAt", expiration.getExpiresAt().toString());
            payload.put("daysUntilExpiration", NOTIFICATION_DAYS_BEFORE);

            String payloadJson = objectMapper.writeValueAsString(payload);
            OutboxEvent event = new OutboxEvent(eventId, "Loyalty.Points.ExpirationWarning", payloadJson);
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create expiration notification event", e);
        }
    }

    private void createExpirationEvent(String customerId, Long points, Long newBalance) {
        try {
            String eventId = UlidCreator.getMonotonicUlid().toLowerCase();
            Map<String, Object> payload = new HashMap<>();
            payload.put("customerId", customerId);
            payload.put("points", points);
            payload.put("newBalance", newBalance);

            String payloadJson = objectMapper.writeValueAsString(payload);
            OutboxEvent event = new OutboxEvent(eventId, "Loyalty.Points.Expired", payloadJson);
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create expiration event", e);
            throw new RuntimeException("Failed to create expiration event", e);
        }
    }
}
