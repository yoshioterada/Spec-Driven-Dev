package com.skishop.platform.coupon.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Service
public class MetricsService {

    private final MeterRegistry meterRegistry;

    // Counters
    private final Counter couponIssuedCounter;
    private final Counter couponRedeemedCounter;
    private final Counter couponRevokedCounter;
    private final Counter couponExpiredCounter;
    private final Counter validationSuccessCounter;
    private final Counter validationFailureCounter;
    private final Counter budgetExceededCounter;
    private final Counter fraudFlaggedCounter;

    // Timers
    private final Timer validationTimer;
    private final Timer issuanceTimer;
    private final Timer redemptionTimer;
    private final Timer ruleEvaluationTimer;

    public MetricsService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;

        // Initialize counters
        this.couponIssuedCounter = Counter.builder("coupon.issued.total")
            .description("Total number of coupons issued")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.couponRedeemedCounter = Counter.builder("coupon.redeemed.total")
            .description("Total number of coupons redeemed")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.couponRevokedCounter = Counter.builder("coupon.revoked.total")
            .description("Total number of coupons revoked")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.couponExpiredCounter = Counter.builder("coupon.expired.total")
            .description("Total number of coupons expired")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.validationSuccessCounter = Counter.builder("coupon.validation.success.total")
            .description("Total number of successful validations")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.validationFailureCounter = Counter.builder("coupon.validation.failure.total")
            .description("Total number of failed validations")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.budgetExceededCounter = Counter.builder("campaign.budget.exceeded.total")
            .description("Total number of budget exceeded events")
            .tag("service", "coupon")
            .register(meterRegistry);

        this.fraudFlaggedCounter = Counter.builder("coupon.fraud.flagged.total")
            .description("Total number of fraud-flagged transactions")
            .tag("service", "coupon")
            .register(meterRegistry);

        // Initialize timers
        this.validationTimer = Timer.builder("coupon.validation.latency")
            .description("Coupon validation latency")
            .tag("service", "coupon")
            .publishPercentiles(0.5, 0.95, 0.99)
            .register(meterRegistry);

        this.issuanceTimer = Timer.builder("coupon.issuance.latency")
            .description("Coupon issuance latency")
            .tag("service", "coupon")
            .publishPercentiles(0.5, 0.95, 0.99)
            .register(meterRegistry);

        this.redemptionTimer = Timer.builder("coupon.redemption.latency")
            .description("Coupon redemption latency")
            .tag("service", "coupon")
            .publishPercentiles(0.5, 0.95, 0.99)
            .register(meterRegistry);

        this.ruleEvaluationTimer = Timer.builder("coupon.rule.evaluation.latency")
            .description("Rule evaluation latency")
            .tag("service", "coupon")
            .publishPercentiles(0.5, 0.95, 0.99)
            .register(meterRegistry);
    }

    public void recordCouponIssued() {
        couponIssuedCounter.increment();
    }

    public void recordCouponRedeemed() {
        couponRedeemedCounter.increment();
    }

    public void recordCouponRevoked() {
        couponRevokedCounter.increment();
    }

    public void recordCouponExpired(int count) {
        couponExpiredCounter.increment(count);
    }

    public void recordValidationSuccess() {
        validationSuccessCounter.increment();
    }

    public void recordValidationFailure(String reason) {
        Counter.builder("coupon.validation.failure.total")
            .tag("service", "coupon")
            .tag("reason", reason)
            .register(meterRegistry)
            .increment();
    }

    public void recordBudgetExceeded(String campaignId) {
        Counter.builder("campaign.budget.exceeded.total")
            .tag("service", "coupon")
            .tag("campaignId", campaignId)
            .register(meterRegistry)
            .increment();
    }

    public void recordFraudFlagged(String reason) {
        Counter.builder("coupon.fraud.flagged.total")
            .tag("service", "coupon")
            .tag("reason", reason)
            .register(meterRegistry)
            .increment();
    }

    public void recordValidationLatency(long duration, TimeUnit unit) {
        validationTimer.record(duration, unit);
    }

    public void recordIssuanceLatency(long duration, TimeUnit unit) {
        issuanceTimer.record(duration, unit);
    }

    public void recordRedemptionLatency(long duration, TimeUnit unit) {
        redemptionTimer.record(duration, unit);
    }

    public void recordRuleEvaluationLatency(long duration, TimeUnit unit) {
        ruleEvaluationTimer.record(duration, unit);
    }

    public Timer.Sample startTimer() {
        return Timer.start(meterRegistry);
    }

    public void recordOutboxBacklog(int count) {
        meterRegistry.gauge("coupon.outbox.backlog.count", count);
    }

    public void recordCacheHitRatio(String cacheName, double ratio) {
        meterRegistry.gauge("coupon.cache.hit_ratio", 
            io.micrometer.core.instrument.Tags.of("cache", cacheName), ratio);
    }
}
