package com.skishop.platform.aiadvise.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Micrometer metrics configuration for Phase 4 - Custom metrics for inference pipeline.
 * 
 * Implements Golden Signals + domain KPIs:
 * - recommendation.inference.latency.p95
 * - recommendation.vector.cache.hit_ratio
 * - recommendation.chain.error.rate
 * - recommendation.outbox.backlog.count
 * - recommendation.feedback.negative_rate
 * - recommendation.vector.drift.score
 * 
 * Aligned with design spec Section 8 (Observability).
 */
@Configuration
public class MetricsConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MetricsConfiguration.class);

    /**
     * Configure common metric tags for all recommendation metrics.
     */
    @Bean
    public io.micrometer.core.instrument.config.MeterFilter commonTags() {
        log.info("Configuring common metric tags");
        return io.micrometer.core.instrument.config.MeterFilter.commonTags(
                Tags.of("service", "ai-advise-service", 
                       "domain", "recommendation",
                       "platform", "ski-shop")
        );
    }

    /**
     * Initialize inference metrics on startup.
     */
    @Bean
    public InferenceMetrics inferenceMetrics(MeterRegistry registry) {
        return new InferenceMetrics(registry);
    }

    /**
     * Inference pipeline metrics holder.
     * Provides methods to record metrics for recommendation generation.
     */
    public static class InferenceMetrics {
        
        private final MeterRegistry registry;

        public InferenceMetrics(MeterRegistry registry) {
            this.registry = registry;
        }

        /**
         * Record inference latency.
         */
        public void recordInferenceLatency(long latencyMs, boolean fallbackUsed) {
            registry.timer("recommendation.inference.latency",
                    Tags.of("fallback", String.valueOf(fallbackUsed)))
                    .record(java.time.Duration.ofMillis(latencyMs));
        }

        /**
         * Record recommendation generation.
         */
        public void recordRecommendationGenerated(String resultType, boolean success) {
            registry.counter("recommendation.generation.total",
                    Tags.of("type", resultType, "success", String.valueOf(success)))
                    .increment();
        }

        /**
         * Record cache hit/miss.
         */
        public void recordCacheAccess(String cacheType, boolean hit) {
            registry.counter("recommendation.cache.access",
                    Tags.of("type", cacheType, "hit", String.valueOf(hit)))
                    .increment();
        }

        /**
         * Record outbox backlog count.
         */
        public void recordOutboxBacklog(long count) {
            registry.gauge("recommendation.outbox.backlog.count", count);
        }

        /**
         * Record feedback with sentiment.
         */
        public void recordFeedback(String sentiment, boolean actionRequired) {
            registry.counter("recommendation.feedback.total",
                    Tags.of("sentiment", sentiment, "action_required", String.valueOf(actionRequired)))
                    .increment();
        }

        /**
         * Record chain error.
         */
        public void recordChainError(String errorType) {
            registry.counter("recommendation.chain.error.total",
                    Tags.of("error_type", errorType))
                    .increment();
        }

        /**
         * Record profile update.
         */
        public void recordProfileUpdate(String updateType) {
            registry.counter("recommendation.profile.update.total",
                    Tags.of("type", updateType))
                    .increment();
        }

        /**
         * Record vector operation.
         */
        public void recordVectorOperation(String operation, long durationMs) {
            registry.timer("recommendation.vector.operation.duration",
                    Tags.of("operation", operation))
                    .record(java.time.Duration.ofMillis(durationMs));
        }
    }
}
