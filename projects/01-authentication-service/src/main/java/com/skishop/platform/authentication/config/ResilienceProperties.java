package com.skishop.platform.authentication.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "auth.resilience")
public class ResilienceProperties {

    private final ComponentProperties oauth = new ComponentProperties();
    private final ServiceBusProperties serviceBus = new ServiceBusProperties();

    public ComponentProperties getOauth() {
        return oauth;
    }

    public ServiceBusProperties getServiceBus() {
        return serviceBus;
    }

    public static class ComponentProperties {

        private final CircuitBreakerProperties circuitBreaker = new CircuitBreakerProperties();
        private final RetryProperties retry = new RetryProperties();

        public CircuitBreakerProperties getCircuitBreaker() {
            return circuitBreaker;
        }

        public RetryProperties getRetry() {
            return retry;
        }
    }

    public static class ServiceBusProperties extends ComponentProperties {

        private final BulkheadProperties bulkhead = new BulkheadProperties();

        public BulkheadProperties getBulkhead() {
            return bulkhead;
        }
    }

    public static class CircuitBreakerProperties {

        private float failureRateThreshold = 30f;
        private float slowCallRateThreshold = 50f;
        private Duration slowCallDuration = Duration.ofSeconds(3);
        private int slidingWindowSize = 50;
        private Duration waitDurationInOpenState = Duration.ofSeconds(20);
        private int minimumNumberOfCalls = 10;

        public float getFailureRateThreshold() {
            return failureRateThreshold;
        }

        public void setFailureRateThreshold(float failureRateThreshold) {
            this.failureRateThreshold = failureRateThreshold;
        }

        public float getSlowCallRateThreshold() {
            return slowCallRateThreshold;
        }

        public void setSlowCallRateThreshold(float slowCallRateThreshold) {
            this.slowCallRateThreshold = slowCallRateThreshold;
        }

        public Duration getSlowCallDuration() {
            return slowCallDuration;
        }

        public void setSlowCallDuration(Duration slowCallDuration) {
            this.slowCallDuration = slowCallDuration;
        }

        public int getSlidingWindowSize() {
            return slidingWindowSize;
        }

        public void setSlidingWindowSize(int slidingWindowSize) {
            this.slidingWindowSize = slidingWindowSize;
        }

        public Duration getWaitDurationInOpenState() {
            return waitDurationInOpenState;
        }

        public void setWaitDurationInOpenState(Duration waitDurationInOpenState) {
            this.waitDurationInOpenState = waitDurationInOpenState;
        }

        public int getMinimumNumberOfCalls() {
            return minimumNumberOfCalls;
        }

        public void setMinimumNumberOfCalls(int minimumNumberOfCalls) {
            this.minimumNumberOfCalls = minimumNumberOfCalls;
        }
    }

    public static class RetryProperties {

        private int maxAttempts = 3;
        private Duration waitDuration = Duration.ofMillis(250);
        private float jitter = 0.2f;
        private Duration maxWaitDuration = Duration.ofSeconds(2);

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getWaitDuration() {
            return waitDuration;
        }

        public void setWaitDuration(Duration waitDuration) {
            this.waitDuration = waitDuration;
        }

        public float getJitter() {
            return jitter;
        }

        public void setJitter(float jitter) {
            this.jitter = jitter;
        }

        public Duration getMaxWaitDuration() {
            return maxWaitDuration;
        }

        public void setMaxWaitDuration(Duration maxWaitDuration) {
            this.maxWaitDuration = maxWaitDuration;
        }
    }

    public static class BulkheadProperties {

        private int maxConcurrentCalls = 10;
        private Duration maxWaitDuration = Duration.ofMillis(500);

        public int getMaxConcurrentCalls() {
            return maxConcurrentCalls;
        }

        public void setMaxConcurrentCalls(int maxConcurrentCalls) {
            this.maxConcurrentCalls = maxConcurrentCalls;
        }

        public Duration getMaxWaitDuration() {
            return maxWaitDuration;
        }

        public void setMaxWaitDuration(Duration maxWaitDuration) {
            this.maxWaitDuration = maxWaitDuration;
        }
    }
}
