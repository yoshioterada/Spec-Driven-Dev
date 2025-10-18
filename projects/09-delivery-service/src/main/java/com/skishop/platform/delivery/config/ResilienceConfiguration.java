package com.skishop.platform.delivery.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Centralized Resilience4j configuration for all external dependencies.
 * 
 * Defines circuit breakers, retry policies, and timeouts for:
 * - Carrier APIs (label generation, tracking updates)
 * - Redis (caching, idempotency, capacity management)
 * - PostgreSQL (database queries and commands)
 * - Webhook processing
 * 
 * @see <a href="https://resilience4j.readme.io/">Resilience4j Documentation</a>
 */
@Configuration
public class ResilienceConfiguration {

    /**
     * Carrier API circuit breaker configuration.
     * 
     * Thresholds:
     * - Failure rate: 10% (production workload validated)
     * - Slow call rate: 50% (calls exceeding timeout threshold)
     * - Sliding window: 60 seconds
     * - Min calls: 10 (prevents premature opening)
     * - Wait duration (open state): 30 seconds
     * - Permitted calls (half-open): 3
     */
    @Bean
    public CircuitBreakerConfig carrierCircuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(10.0f)           // 10% failure rate opens circuit
                .slowCallRateThreshold(50.0f)          // 50% slow calls opens circuit
                .slowCallDurationThreshold(Duration.ofSeconds(2))
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.TIME_BASED)
                .slidingWindowSize(60)                  // 60 second window
                .minimumNumberOfCalls(10)              // Min 10 calls before evaluation
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
    }

    /**
     * Redis circuit breaker configuration.
     * 
     * More permissive than carrier (caching is non-critical):
     * - Failure rate: 20%
     * - Sliding window: 30 seconds
     * - Faster recovery: 15 seconds in open state
     */
    @Bean
    public CircuitBreakerConfig redisCircuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(20.0f)           // 20% failure rate
                .slowCallRateThreshold(60.0f)
                .slowCallDurationThreshold(Duration.ofMillis(400))
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.TIME_BASED)
                .slidingWindowSize(30)                  // 30 second window
                .minimumNumberOfCalls(5)
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .permittedNumberOfCallsInHalfOpenState(5)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
    }

    /**
     * Database circuit breaker configuration.
     * 
     * Conservative thresholds (DB is critical):
     * - Failure rate: 15%
     * - Sliding window: 60 seconds
     * - Longer recovery: 45 seconds
     */
    @Bean
    public CircuitBreakerConfig databaseCircuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(15.0f)           // 15% failure rate
                .slowCallRateThreshold(40.0f)
                .slowCallDurationThreshold(Duration.ofSeconds(4))
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.TIME_BASED)
                .slidingWindowSize(60)
                .minimumNumberOfCalls(10)
                .waitDurationInOpenState(Duration.ofSeconds(45))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
    }

    /**
     * Carrier API retry configuration.
     * 
     * Exponential backoff:
     * - Attempt 1: immediate
     * - Attempt 2: 100ms delay
     * - Attempt 3: 300ms delay
     * - Max attempts: 3
     */
    @Bean
    public RetryConfig carrierRetryConfig() {
        return RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(100))
                .intervalFunction(io.github.resilience4j.core.IntervalFunction.ofExponentialBackoff(
                        Duration.ofMillis(100), 3.0))  // 100ms, 300ms, 900ms
                .retryExceptions(
                        java.io.IOException.class,
                        java.net.SocketTimeoutException.class,
                        org.springframework.web.client.ResourceAccessException.class)
                .ignoreExceptions(
                        IllegalArgumentException.class,
                        javax.validation.ValidationException.class)
                .build();
    }

    /**
     * Redis retry configuration.
     * 
     * Fixed delay (cache misses are cheap):
     * - Attempt 1: immediate
     * - Attempt 2: 100ms delay
     * - Max attempts: 2
     */
    @Bean
    public RetryConfig redisRetryConfig() {
        return RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(100))
                .retryExceptions(
                        org.springframework.data.redis.RedisConnectionFailureException.class,
                        java.util.concurrent.TimeoutException.class)
                .build();
    }

    /**
     * Database retry configuration.
     * 
     * Single retry with fixed delay:
     * - Attempt 1: immediate
     * - Attempt 2: 200ms delay
     * - Max attempts: 2 (DB issues usually require manual intervention)
     */
    @Bean
    public RetryConfig databaseRetryConfig() {
        return RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(200))
                .retryExceptions(
                        org.springframework.dao.TransientDataAccessException.class,
                        org.springframework.dao.RecoverableDataAccessException.class)
                .ignoreExceptions(
                        org.springframework.dao.DataIntegrityViolationException.class,
                        javax.persistence.OptimisticLockException.class)
                .build();
    }

    /**
     * Carrier API timeout configuration.
     * 
     * Label generation typically completes in 500-1500ms.
     * Timeout set to 3 seconds (p99 + buffer).
     */
    @Bean
    public TimeLimiterConfig carrierTimeLimiterConfig() {
        return TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(3))
                .cancelRunningFuture(true)
                .build();
    }

    /**
     * Redis timeout configuration.
     * 
     * Cache operations should be fast.
     * Timeout set to 500ms (p99 + buffer).
     */
    @Bean
    public TimeLimiterConfig redisTimeLimiterConfig() {
        return TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(500))
                .cancelRunningFuture(true)
                .build();
    }

    /**
     * Database timeout configuration.
     * 
     * Query timeout set to 5 seconds.
     * Prevents long-running queries from blocking.
     */
    @Bean
    public TimeLimiterConfig databaseTimeLimiterConfig() {
        return TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(5))
                .cancelRunningFuture(false)  // Let DB finish query
                .build();
    }

    /**
     * Webhook processing timeout configuration.
     * 
     * Webhook handlers should complete quickly.
     * Timeout set to 2 seconds.
     */
    @Bean
    public TimeLimiterConfig webhookTimeLimiterConfig() {
        return TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(2))
                .cancelRunningFuture(true)
                .build();
    }
}
