package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.FeedbackMessage;
import com.skishop.platform.aiadvise.domain.OutboxMessage;
import com.skishop.platform.aiadvise.repository.FeedbackMessageRepository;
import com.skishop.platform.aiadvise.repository.OutboxMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Safety Automation Service for Phase 4 - Automated safety responses.
 * 
 * Implements automated safety responders that:
 * - Monitor negative feedback spikes
 * - Detect potential prompt injection attempts (future)
 * - Activate safety flags when thresholds are breached
 * - Emit audit events for operations team
 * - Send notifications to Teams channel
 * 
 * Aligned with design spec Section 6 (Safety & Guardrails).
 */
@Service
public class SafetyAutomationService {

    private static final Logger log = LoggerFactory.getLogger(SafetyAutomationService.class);

    private final FeedbackMessageRepository feedbackRepository;
    private final OutboxMessageRepository outboxRepository;

    @Value("${safety.negative-feedback.threshold:0.15}")
    private double negativeFeedbackThreshold;

    @Value("${safety.monitoring.enabled:true}")
    private boolean monitoringEnabled;

    @Value("${safety.readonly-mode.enabled:false}")
    private boolean readOnlyModeEnabled;

    public SafetyAutomationService(
            FeedbackMessageRepository feedbackRepository,
            OutboxMessageRepository outboxRepository) {
        this.feedbackRepository = feedbackRepository;
        this.outboxRepository = outboxRepository;
    }

    /**
     * Scheduled check for safety violations (runs every 5 minutes).
     * Monitors negative feedback rate and triggers safety responses if needed.
     */
    @Scheduled(fixedDelay = 300000, initialDelay = 60000) // 5 minutes
    @Transactional
    public void performSafetyCheck() {
        if (!monitoringEnabled) {
            return;
        }

        log.debug("Performing scheduled safety check");

        try {
            checkNegativeFeedbackRate();
            // Future: checkPromptInjectionAttempts();
            // Future: checkAnomalousRecommendationPatterns();
        } catch (Exception e) {
            log.error("Error during safety check", e);
        }
    }

    /**
     * Check negative feedback rate and trigger safety response if threshold exceeded.
     */
    private void checkNegativeFeedbackRate() {
        Instant oneHourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
        
        List<FeedbackMessage> recentFeedback = feedbackRepository.findAll().stream()
                .filter(f -> f.getCreatedAt().toInstant().isAfter(oneHourAgo))
                .toList();

        if (recentFeedback.isEmpty()) {
            return;
        }

        long negativeCount = recentFeedback.stream()
                .filter(f -> f.getSentiment() == FeedbackMessage.SentimentType.NEGATIVE ||
                             f.getSentiment() == FeedbackMessage.SentimentType.VERY_NEGATIVE)
                .count();

        double negativeRate = (double) negativeCount / recentFeedback.size();

        log.info("Negative feedback rate: {:.2f}% ({}/{} in last hour)", 
                negativeRate * 100, negativeCount, recentFeedback.size());

        if (negativeRate > negativeFeedbackThreshold) {
            log.warn("SAFETY ALERT: Negative feedback rate {:.2f}% exceeds threshold {:.2f}%", 
                    negativeRate * 100, negativeFeedbackThreshold * 100);
            
            triggerSafetyResponse(
                    "NEGATIVE_FEEDBACK_SPIKE",
                    String.format("Negative feedback rate %.2f%% exceeds threshold %.2f%%",
                            negativeRate * 100, negativeFeedbackThreshold * 100),
                    Map.of(
                            "negativeRate", negativeRate,
                            "threshold", negativeFeedbackThreshold,
                            "negativeCount", negativeCount,
                            "totalCount", recentFeedback.size()
                    )
            );
        }
    }

    /**
     * Trigger safety response and emit audit events.
     */
    private void triggerSafetyResponse(String safetyEventType, String description, Map<String, Object> metadata) {
        log.warn("Triggering safety response: {} - {}", safetyEventType, description);

        // Create audit event
        OutboxMessage auditEvent = new OutboxMessage();
        auditEvent.setEventType("Recommendation.Safety.AlertTriggered");
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("eventType", safetyEventType);
        payload.put("description", description);
        payload.put("metadata", metadata);
        payload.put("timestamp", Instant.now().toString());
        payload.put("readOnlyModeEnabled", readOnlyModeEnabled);
        
        auditEvent.setPayload(payload);
        auditEvent.setStatus(OutboxMessage.OutboxStatus.PENDING);
        auditEvent.setRetryCount(0);
        
        outboxRepository.save(auditEvent);

        log.info("Safety audit event created: {}", auditEvent.getId());

        // Future: Send notification to Teams channel
        // Future: Toggle feature flag SAFE_RECO_READ_ONLY_MODE
        // Future: Update monitoring dashboard with alert marker
    }

    /**
     * Manual trigger for safety mode (for testing or emergency).
     */
    public void activateReadOnlyMode(String reason) {
        log.warn("SAFETY: Activating read-only mode - reason: {}", reason);
        
        triggerSafetyResponse(
                "MANUAL_READONLY_ACTIVATION",
                reason,
                Map.of("activatedBy", "manual", "timestamp", Instant.now())
        );
    }

    /**
     * Get current safety status.
     */
    @Transactional(readOnly = true)
    public SafetyStatus getSafetyStatus() {
        Instant oneHourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
        
        List<FeedbackMessage> recentFeedback = feedbackRepository.findAll().stream()
                .filter(f -> f.getCreatedAt().toInstant().isAfter(oneHourAgo))
                .toList();

        long negativeCount = recentFeedback.stream()
                .filter(f -> f.getSentiment() == FeedbackMessage.SentimentType.NEGATIVE ||
                             f.getSentiment() == FeedbackMessage.SentimentType.VERY_NEGATIVE)
                .count();

        double negativeRate = recentFeedback.isEmpty() ? 0.0 : (double) negativeCount / recentFeedback.size();

        return new SafetyStatus(
                monitoringEnabled,
                readOnlyModeEnabled,
                negativeRate,
                negativeFeedbackThreshold,
                negativeRate > negativeFeedbackThreshold,
                Instant.now()
        );
    }

    /**
     * Safety status record.
     */
    public record SafetyStatus(
            boolean monitoringEnabled,
            boolean readOnlyModeEnabled,
            double currentNegativeFeedbackRate,
            double negativeFeedbackThreshold,
            boolean alertActive,
            Instant checkedAt
    ) {}
}
