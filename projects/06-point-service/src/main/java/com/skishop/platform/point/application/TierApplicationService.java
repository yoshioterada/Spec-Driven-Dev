package com.skishop.platform.point.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.point.domain.model.*;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.TierProgressRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class TierApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(TierApplicationService.class);

    // Tier thresholds (annual spend in currency units)
    private static final BigDecimal SILVER_THRESHOLD = new BigDecimal("50000");
    private static final BigDecimal GOLD_THRESHOLD = new BigDecimal("150000");
    private static final BigDecimal PLATINUM_THRESHOLD = new BigDecimal("300000");

    private final TierProgressRepository tierProgressRepository;
    private final PointsBalanceRepository balanceRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public TierApplicationService(
            TierProgressRepository tierProgressRepository,
            PointsBalanceRepository balanceRepository,
            OutboxEventRepository outboxRepository,
            ObjectMapper objectMapper) {
        this.tierProgressRepository = tierProgressRepository;
        this.balanceRepository = balanceRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public TierLevel evaluateTier(String customerId) {
        logger.info("Evaluating tier for customer {}", customerId);

        // Get or create tier progress
        TierProgress progress = tierProgressRepository.findByCustomerId(customerId)
                .orElseGet(() -> {
                    TierProgress newProgress = new TierProgress(customerId);
                    return tierProgressRepository.save(newProgress);
                });

        // Calculate new tier based on annual spend
        TierLevel oldTier = progress.getCurrentTier();
        TierLevel newTier = calculateTierFromSpend(progress.getAnnualSpend());

        // Update tier if changed
        if (oldTier != newTier) {
            progress.updateTier(newTier);
            tierProgressRepository.save(progress);

            // Update balance tier
            Optional<PointsBalance> balance = balanceRepository.findByCustomerId(customerId);
            balance.ifPresent(b -> {
                b.setTier(newTier);
                balanceRepository.save(b);
            });

            // Create tier update event
            createTierUpdateEvent(customerId, oldTier, newTier, progress.getAnnualSpend());

            logger.info("Tier updated for customer {} from {} to {}", customerId, oldTier, newTier);
        } else {
            logger.debug("No tier change for customer {}, remains at {}", customerId, oldTier);
        }

        return newTier;
    }

    @Transactional
    public void recordSpend(String customerId, BigDecimal amount) {
        logger.debug("Recording spend of {} for customer {}", amount, customerId);

        TierProgress progress = tierProgressRepository.findByCustomerId(customerId)
                .orElseGet(() -> {
                    TierProgress newProgress = new TierProgress(customerId);
                    return tierProgressRepository.save(newProgress);
                });

        progress.addSpend(amount);
        tierProgressRepository.save(progress);

        // Evaluate tier after spend update
        evaluateTier(customerId);
    }

    @Transactional
    public void recordPointsEarned(String customerId, Long points) {
        TierProgress progress = tierProgressRepository.findByCustomerId(customerId)
                .orElseGet(() -> {
                    TierProgress newProgress = new TierProgress(customerId);
                    return tierProgressRepository.save(newProgress);
                });

        progress.addPointsEarned(points);
        tierProgressRepository.save(progress);
    }

    @Transactional(readOnly = true)
    public Optional<TierProgress> getTierProgress(String customerId) {
        return tierProgressRepository.findByCustomerId(customerId);
    }

    private TierLevel calculateTierFromSpend(BigDecimal annualSpend) {
        if (annualSpend.compareTo(PLATINUM_THRESHOLD) >= 0) {
            return TierLevel.PLATINUM;
        } else if (annualSpend.compareTo(GOLD_THRESHOLD) >= 0) {
            return TierLevel.GOLD;
        } else if (annualSpend.compareTo(SILVER_THRESHOLD) >= 0) {
            return TierLevel.SILVER;
        } else {
            return TierLevel.BRONZE;
        }
    }

    private void createTierUpdateEvent(String customerId, TierLevel oldTier, TierLevel newTier, BigDecimal annualSpend) {
        try {
            String eventId = UlidCreator.getMonotonicUlid().toLowerCase();
            Map<String, Object> payload = new HashMap<>();
            payload.put("customerId", customerId);
            payload.put("oldTier", oldTier.name());
            payload.put("newTier", newTier.name());
            payload.put("annualSpend", annualSpend.toString());

            String payloadJson = objectMapper.writeValueAsString(payload);
            OutboxEvent event = new OutboxEvent(eventId, "Loyalty.Tier.Updated", payloadJson);
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create tier update outbox event", e);
            throw new RuntimeException("Failed to create tier update outbox event", e);
        }
    }
}
