package com.skishop.platform.support.application.service;

import com.skishop.platform.support.domain.entity.CaseSLATimer;
import com.skishop.platform.support.domain.entity.OutboxEvent;
import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.repository.CaseSLATimerRepository;
import com.skishop.platform.support.domain.repository.OutboxEventRepository;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.SLAType;
import com.skishop.platform.support.domain.valueobject.TimerStatus;
import com.skishop.platform.support.infrastructure.config.SLAConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * SLA Scheduler Service managing timer lifecycle with Redis-backed ZSET queue.
 * Handles timer creation, breach detection, and snooze/resume operations per spec Section 7.3.1.
 */
@Service
public class SLASchedulerService {

    private static final Logger log = LoggerFactory.getLogger(SLASchedulerService.class);
    private static final String TIMER_QUEUE_KEY = "support:sla:timers";
    private static final long IMMINENT_THRESHOLD_MINUTES = 15;

    private final CaseSLATimerRepository timerRepository;
    private final SupportCaseRepository caseRepository;
    private final OutboxEventRepository outboxRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final MeterRegistry meterRegistry;
    private final SLAConfiguration slaConfiguration;

    public SLASchedulerService(
        CaseSLATimerRepository timerRepository,
        SupportCaseRepository caseRepository,
        OutboxEventRepository outboxRepository,
        RedisTemplate<String, String> redisTemplate,
        MeterRegistry meterRegistry,
        SLAConfiguration slaConfiguration
    ) {
        this.timerRepository = timerRepository;
        this.caseRepository = caseRepository;
        this.outboxRepository = outboxRepository;
        this.redisTemplate = redisTemplate;
        this.meterRegistry = meterRegistry;
        this.slaConfiguration = slaConfiguration;
    }

    /**
     * Schedule SLA timers for a newly created case.
     * Creates response and resolution timers based on severity.
     */
    @Transactional
    public void scheduleTimers(SupportCase supportCase) {
        log.info("Scheduling SLA timers for case: {}", supportCase.getCaseId());

        // Create response timer
        CaseSLATimer responseTimer = new CaseSLATimer(
            supportCase.getCaseId(),
            SLAType.RESPONSE,
            supportCase.getResponseDueAt()
        );
        responseTimer = timerRepository.save(responseTimer);
        
        // Add to Redis ZSET with score as epoch timestamp
        redisTemplate.opsForZSet().add(
            TIMER_QUEUE_KEY,
            responseTimer.getTimerId(),
            supportCase.getResponseDueAt().getEpochSecond()
        );

        // Create resolution timer
        CaseSLATimer resolutionTimer = new CaseSLATimer(
            supportCase.getCaseId(),
            SLAType.RESOLUTION,
            supportCase.getResolutionDueAt()
        );
        resolutionTimer = timerRepository.save(resolutionTimer);
        
        redisTemplate.opsForZSet().add(
            TIMER_QUEUE_KEY,
            resolutionTimer.getTimerId(),
            supportCase.getResolutionDueAt().getEpochSecond()
        );

        log.info("Scheduled SLA timers for case {}: response={}, resolution={}",
            supportCase.getCaseId(), responseTimer.getTimerId(), resolutionTimer.getTimerId());
    }

    /**
     * Process due timers in batch (called by scheduled tick).
     * Detects imminent breaches and actual breaches, publishes events.
     */
    @Scheduled(fixedDelay = 60000) // Every minute
    @Transactional
    public void processDueTimers() {
        long startTime = System.currentTimeMillis();
        Instant now = Instant.now();
        Instant imminent Threshold = now.plus(IMMINENT_THRESHOLD_MINUTES, ChronoUnit.MINUTES);

        // Find timers due within next 15 minutes or already due
        List<CaseSLATimer> dueTimers = timerRepository.findDueTimers(imminentThreshold);

        for (CaseSLATimer timer : dueTimers) {
            if (timer.getStatus() == TimerStatus.SNOOZED) {
                continue; // Skip snoozed timers
            }

            long minutesRemaining = ChronoUnit.MINUTES.between(now, timer.getDueAt());
            
            if (minutesRemaining <= 0) {
                // SLA breached
                handleSLABreach(timer, now);
            } else if (minutesRemaining <= IMMINENT_THRESHOLD_MINUTES && timer.getStatus() == TimerStatus.ACTIVE) {
                // SLA breach imminent
                handleImminentBreach(timer, minutesRemaining);
            }
        }

        // Record drift metric
        long processingTime = System.currentTimeMillis() - startTime;
        meterRegistry.gauge("support.sla.timer.drift.seconds", processingTime / 1000.0);
        
        log.debug("Processed {} due timers in {}ms", dueTimers.size(), processingTime);
    }

    private void handleSLABreach(CaseSLATimer timer, Instant breachTime) {
        if (timer.getStatus() == TimerStatus.BREACHED) {
            return; // Already handled
        }

        timer.markBreached();
        timerRepository.save(timer);

        // Remove from Redis queue
        redisTemplate.opsForZSet().remove(TIMER_QUEUE_KEY, timer.getTimerId());

        // Publish breach event
        SupportCase supportCase = caseRepository.findById(timer.getCaseId())
            .orElseThrow(() -> new IllegalStateException("Case not found: " + timer.getCaseId()));

        OutboxEvent breachEvent = new OutboxEvent(
            "SupportCase",
            timer.getCaseId(),
            "Support.Case.SLABreached",
            Map.of(
                "caseId", timer.getCaseId(),
                "slaType", timer.getSlaType().name(),
                "breachTimestamp", breachTime.toString(),
                "severity", supportCase.getSeverity().name(),
                "category", supportCase.getCategory()
            )
        );
        outboxRepository.save(breachEvent);

        // Increment breach metric
        meterRegistry.counter(
            "support.sla.breach." + timer.getSlaType().name().toLowerCase() + ".total",
            "severity", supportCase.getSeverity().name()
        ).increment();

        log.warn("SLA breached for case {}: type={}, dueAt={}",
            timer.getCaseId(), timer.getSlaType(), timer.getDueAt());
    }

    private void handleImminentBreach(CaseSLATimer timer, long minutesRemaining) {
        timer.markWarned();
        timerRepository.save(timer);

        SupportCase supportCase = caseRepository.findById(timer.getCaseId())
            .orElseThrow(() -> new IllegalStateException("Case not found: " + timer.getCaseId()));

        OutboxEvent imminentEvent = new OutboxEvent(
            "SupportCase",
            timer.getCaseId(),
            "Support.Case.SLABreachImminent",
            Map.of(
                "caseId", timer.getCaseId(),
                "slaType", timer.getSlaType().name(),
                "remainingMinutes", minutesRemaining,
                "dueAt", timer.getDueAt().toString(),
                "severity", supportCase.getSeverity().name()
            )
        );
        outboxRepository.save(imminentEvent);

        log.info("SLA breach imminent for case {}: type={}, remaining={}min",
            timer.getCaseId(), timer.getSlaType(), minutesRemaining);
    }

    /**
     * Snooze a timer to pause SLA tracking.
     */
    @Transactional
    public void snoozeTimer(String caseId, String timerId, Instant snoozeUntil, String reason) {
        CaseSLATimer timer = timerRepository.findById(timerId)
            .orElseThrow(() -> new IllegalArgumentException("Timer not found: " + timerId));

        if (!timer.getCaseId().equals(caseId)) {
            throw new IllegalArgumentException("Timer does not belong to case: " + caseId);
        }

        timer.snooze(snoozeUntil);
        timerRepository.save(timer);

        // Update Redis score
        redisTemplate.opsForZSet().add(
            TIMER_QUEUE_KEY,
            timerId,
            snoozeUntil.getEpochSecond()
        );

        log.info("Snoozed timer {} for case {} until {}: reason={}",
            timerId, caseId, snoozeUntil, reason);
    }

    /**
     * Resume a snoozed timer.
     */
    @Transactional
    public void resumeTimer(String caseId, String timerId) {
        CaseSLATimer timer = timerRepository.findById(timerId)
            .orElseThrow(() -> new IllegalArgumentException("Timer not found: " + timerId));

        if (!timer.getCaseId().equals(caseId)) {
            throw new IllegalArgumentException("Timer does not belong to case: " + caseId);
        }

        timer.resume();
        timerRepository.save(timer);

        // Restore original due date in Redis
        redisTemplate.opsForZSet().add(
            TIMER_QUEUE_KEY,
            timerId,
            timer.getDueAt().getEpochSecond()
        );

        log.info("Resumed timer {} for case {}", timerId, caseId);
    }

    /**
     * Cancel all timers for a case (e.g., when case is closed).
     */
    @Transactional
    public void cancelTimers(String caseId) {
        List<CaseSLATimer> timers = timerRepository.findByCaseId(caseId);
        
        for (CaseSLATimer timer : timers) {
            if (timer.getStatus() == TimerStatus.ACTIVE || timer.getStatus() == TimerStatus.SNOOZED) {
                timer.markCompleted();
                timerRepository.save(timer);
                
                // Remove from Redis
                redisTemplate.opsForZSet().remove(TIMER_QUEUE_KEY, timer.getTimerId());
            }
        }

        log.info("Cancelled {} timers for case {}", timers.size(), caseId);
    }
}
