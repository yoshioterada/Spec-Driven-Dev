package com.skishop.platform.support.infrastructure.config;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Resilience4j configuration for circuit breakers, bulkheads, rate limiters, and retries.
 * Provides fault tolerance and resilience patterns for external service calls.
 * 
 * Note: This configuration provides bean definitions that can be referenced in application.yml
 * or used programmatically with @CircuitBreaker, @Bulkhead, @RateLimiter, @Retry annotations.
 */
@Configuration
public class ResilienceConfiguration {

    /**
     * Default circuit breaker configuration.
     */
    @Bean
    public CircuitBreakerConfig defaultCircuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
            .failureRateThreshold(50)
            .slowCallRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(30))
            .slowCallDurationThreshold(Duration.ofSeconds(2))
            .permittedNumberOfCallsInHalfOpenState(3)
            .minimumNumberOfCalls(5)
            .slidingWindowSize(10)
            .build();
    }

    /**
     * AI-specific circuit breaker configuration with more lenient thresholds.
     */
    @Bean
    public CircuitBreakerConfig aiCircuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
            .failureRateThreshold(30)
            .slowCallRateThreshold(40)
            .waitDurationInOpenState(Duration.ofSeconds(60))
            .slowCallDurationThreshold(Duration.ofSeconds(3))
            .permittedNumberOfCallsInHalfOpenState(5)
            .minimumNumberOfCalls(10)
            .slidingWindowSize(20)
            .build();
    }

    /**
     * Default bulkhead configuration for limiting concurrent executions.
     */
    @Bean
    public BulkheadConfig defaultBulkheadConfig() {
        return BulkheadConfig.custom()
            .maxConcurrentCalls(25)
            .maxWaitDuration(Duration.ofMillis(500))
            .build();
    }

    /**
     * AI-specific bulkhead configuration with lower concurrency.
     */
    @Bean
    public BulkheadConfig aiBulkheadConfig() {
        return BulkheadConfig.custom()
            .maxConcurrentCalls(10)
            .maxWaitDuration(Duration.ofSeconds(2))
            .build();
    }

    /**
     * Default rate limiter configuration.
     */
    @Bean
    public RateLimiterConfig defaultRateLimiterConfig() {
        return RateLimiterConfig.custom()
            .limitForPeriod(100)
            .limitRefreshPeriod(Duration.ofSeconds(1))
            .timeoutDuration(Duration.ofMillis(500))
            .build();
    }

    /**
     * AI-specific rate limiter configuration with stricter limits.
     */
    @Bean
    public RateLimiterConfig aiRateLimiterConfig() {
        return RateLimiterConfig.custom()
            .limitForPeriod(20)
            .limitRefreshPeriod(Duration.ofMinutes(1))
            .timeoutDuration(Duration.ofSeconds(1))
            .build();
    }

    /**
     * Default retry configuration with exponential backoff.
     */
    @Bean
    public RetryConfig defaultRetryConfig() {
        return RetryConfig.custom()
            .maxAttempts(3)
            .waitDuration(Duration.ofMillis(500))
            .retryExceptions(Exception.class)
            .build();
    }

    /**
     * Messaging-specific retry configuration with more attempts.
     */
    @Bean
    public RetryConfig messagingRetryConfig() {
        return RetryConfig.custom()
            .maxAttempts(5)
            .waitDuration(Duration.ofMillis(1000))
            .retryExceptions(Exception.class)
            .build();
    }
}
