package com.skishop.platform.point.observability;

import com.skishop.platform.point.config.MetricsConfig.LoyaltyMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class MetricsService {

    private final MeterRegistry registry;

    public MetricsService(MeterRegistry registry) {
        this.registry = registry;
    }

    /**
     * Records point accrual latency.
     */
    public void recordAccrualLatency(Duration duration, String status) {
        Timer.builder(LoyaltyMetrics.POINTS_ACCRUAL_LATENCY)
                .tag(LoyaltyMetrics.TAG_STATUS, status)
                .register(registry)
                .record(duration);
    }

    /**
     * Records point redemption latency.
     */
    public void recordRedemptionLatency(Duration duration, String operation, String status) {
        Timer.builder(LoyaltyMetrics.POINTS_REDEMPTION_LATENCY)
                .tag(LoyaltyMetrics.TAG_OPERATION, operation)
                .tag(LoyaltyMetrics.TAG_STATUS, status)
                .register(registry)
                .record(duration);
    }

    /**
     * Records reservation failure.
     */
    public void recordReservationFailure(String reason) {
        Counter.builder(LoyaltyMetrics.RESERVATION_FAILURE_RATE)
                .tag("reason", reason)
                .register(registry)
                .increment();
    }

    /**
     * Records outbox backlog count.
     */
    public void recordOutboxBacklog(long count) {
        registry.gauge(LoyaltyMetrics.OUTBOX_BACKLOG_COUNT, count);
    }

    /**
     * Records expiration job duration.
     */
    public void recordExpirationJobDuration(String jobType, Duration duration) {
        Timer.builder(LoyaltyMetrics.EXPIRATION_JOB_DURATION)
                .tag("job_type", jobType)
                .register(registry)
                .record(duration);
    }

    /**
     * Records tier update success/failure.
     */
    public void recordTierUpdate(String fromTier, String toTier, boolean success) {
        Counter.builder(LoyaltyMetrics.TIER_UPDATE_SUCCESS_RATE)
                .tag("from_tier", fromTier)
                .tag("to_tier", toTier)
                .tag(LoyaltyMetrics.TAG_STATUS, success ? "success" : "failure")
                .register(registry)
                .increment();
    }

    /**
     * Records balance query latency.
     */
    public void recordBalanceQueryLatency(Duration duration) {
        Timer.builder(LoyaltyMetrics.BALANCE_QUERY_LATENCY)
                .register(registry)
                .record(duration);
    }

    /**
     * Records journal entry creation.
     */
    public void recordJournalEntry(String journalType) {
        Counter.builder(LoyaltyMetrics.JOURNAL_ENTRY_COUNT)
                .tag("type", journalType)
                .register(registry)
                .increment();
    }

    /**
     * Creates a timer sample for measuring operation duration.
     */
    public Timer.Sample startTimer() {
        return Timer.start(registry);
    }

    /**
     * Records a custom gauge value.
     */
    public void recordGauge(String name, double value, Iterable<Tag> tags) {
        registry.gauge(name, tags, value);
    }

    /**
     * Increments a custom counter.
     */
    public void incrementCounter(String name, Iterable<Tag> tags) {
        Counter.builder(name)
                .tags(tags)
                .register(registry)
                .increment();
    }
}
