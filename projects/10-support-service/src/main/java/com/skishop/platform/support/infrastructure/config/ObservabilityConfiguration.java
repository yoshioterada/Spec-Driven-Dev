package com.skishop.platform.support.infrastructure.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Observability configuration for custom metrics and monitoring.
 * Defines domain-specific metrics for support service operations.
 */
@Configuration
public class ObservabilityConfiguration {

    /**
     * Register custom support service metrics.
     */
    @Bean
    public MeterBinder supportMetrics() {
        return registry -> {
            // These metrics will be incremented by application services
            // Case lifecycle metrics
            registry.counter("support.case.created.total", 
                "Total number of support cases created");
            registry.counter("support.case.closed.total", 
                "Total number of support cases closed");
            registry.counter("support.case.escalated.total", 
                "Total number of support cases escalated");
            
            // SLA metrics
            registry.counter("support.sla.breach.response.total", 
                "Total number of response SLA breaches");
            registry.counter("support.sla.breach.resolution.total", 
                "Total number of resolution SLA breaches");
            
            // Event processing metrics
            registry.counter("support.event.ingested.total",
                "Total number of external events processed");
            registry.counter("support.event.ingestion.failure.total",
                "Total number of event ingestion failures");
            
            // Outbox metrics
            registry.counter("support.outbox.published.total",
                "Total number of outbox events published");
            registry.counter("support.outbox.failure.total",
                "Total number of outbox publication failures");
            
            // AI metrics are already defined in CaseAIService
        };
    }

    /**
     * Configure additional observability settings.
     */
    @Bean
    public ObservabilitySettings observabilitySettings() {
        return new ObservabilitySettings();
    }

    /**
     * Settings for observability features.
     */
    public static class ObservabilitySettings {
        private boolean tracingEnabled = true;
        private double tracingSampleRate = 0.1;
        private boolean metricsEnabled = true;

        public boolean isTracingEnabled() {
            return tracingEnabled;
        }

        public void setTracingEnabled(boolean tracingEnabled) {
            this.tracingEnabled = tracingEnabled;
        }

        public double getTracingSampleRate() {
            return tracingSampleRate;
        }

        public void setTracingSampleRate(double tracingSampleRate) {
            this.tracingSampleRate = tracingSampleRate;
        }

        public boolean isMetricsEnabled() {
            return metricsEnabled;
        }

        public void setMetricsEnabled(boolean metricsEnabled) {
            this.metricsEnabled = metricsEnabled;
        }
    }
}
