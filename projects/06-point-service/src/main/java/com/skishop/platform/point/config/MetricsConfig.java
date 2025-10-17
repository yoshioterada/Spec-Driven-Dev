package com.skishop.platform.point.config;

import org.springframework.context.annotation.Configuration;

@Configuration
public class MetricsConfig {

    /**
     * Custom metrics for loyalty operations.
     * These can be used throughout the application to track business KPIs.
     */
    public static class LoyaltyMetrics {
        
        // Metric names following the domain.entity.metric pattern
        public static final String POINTS_ACCRUAL_LATENCY = "loyalty.points.accrual.latency";
        public static final String POINTS_REDEMPTION_LATENCY = "loyalty.points.redemption.latency";
        public static final String RESERVATION_FAILURE_RATE = "loyalty.reservation.failure.rate";
        public static final String OUTBOX_BACKLOG_COUNT = "loyalty.outbox.backlog.count";
        public static final String EXPIRATION_JOB_DURATION = "loyalty.expiration.job.duration";
        public static final String TIER_UPDATE_SUCCESS_RATE = "loyalty.tier.update.success_rate";
        public static final String BALANCE_QUERY_LATENCY = "loyalty.balance.query.latency";
        public static final String JOURNAL_ENTRY_COUNT = "loyalty.journal.entry.count";
        
        // Tags
        public static final String TAG_OPERATION = "operation";
        public static final String TAG_STATUS = "status";
        public static final String TAG_TIER = "tier";
        public static final String TAG_EVENT_TYPE = "event_type";
        
        private LoyaltyMetrics() {
            // Utility class
        }
    }
}
