package com.skishop.platform.cart.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Resilience4j configuration for payment cart service.
 * Implements circuit breaker, retry, bulkhead, and time limiter patterns.
 */
@Configuration
public class ResilienceConfig {

    /**
     * Circuit breaker registry with custom configurations.
     */
    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry() {
        // Payment gateway circuit breaker - strict thresholds
        CircuitBreakerConfig paymentConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(20)
                .failureRateThreshold(10.0f) // Open at 10% failure rate
                .slowCallRateThreshold(20.0f) // Open at 20% slow calls
                .slowCallDurationThreshold(Duration.ofSeconds(3))
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(5)
                .minimumNumberOfCalls(10)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .recordExceptions(Exception.class)
                .build();

        // Inventory service circuit breaker - moderate thresholds
        CircuitBreakerConfig inventoryConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(30)
                .failureRateThreshold(20.0f)
                .slowCallRateThreshold(30.0f)
                .slowCallDurationThreshold(Duration.ofSeconds(2))
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .permittedNumberOfCallsInHalfOpenState(3)
                .minimumNumberOfCalls(10)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        // Coupon/Loyalty service circuit breaker - relaxed thresholds
        CircuitBreakerConfig couponConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(40)
                .failureRateThreshold(30.0f)
                .slowCallRateThreshold(40.0f)
                .slowCallDurationThreshold(Duration.ofSeconds(2))
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .permittedNumberOfCallsInHalfOpenState(3)
                .minimumNumberOfCalls(5)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        registry.addConfiguration("payment", paymentConfig);
        registry.addConfiguration("inventory", inventoryConfig);
        registry.addConfiguration("coupon", couponConfig);
        registry.addConfiguration("loyalty", couponConfig);

        return registry;
    }

    /**
     * Retry registry with custom configurations.
     */
    @Bean
    public RetryRegistry retryRegistry() {
        // Payment gateway retry - conservative with jitter
        RetryConfig paymentRetry = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(500))
                .intervalFunction(io.github.resilience4j.core.IntervalFunction
                        .ofExponentialRandomBackoff(500, 2.0, 0.5)) // 500ms base, 2x multiplier, 50% jitter
                .retryOnException(e -> !(e instanceof IllegalStateException))
                .build();

        // Inventory service retry - moderate
        RetryConfig inventoryRetry = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(300))
                .intervalFunction(io.github.resilience4j.core.IntervalFunction
                        .ofExponentialRandomBackoff(300, 2.0, 0.5))
                .build();

        // Coupon/Loyalty retry - aggressive
        RetryConfig couponRetry = RetryConfig.custom()
                .maxAttempts(5)
                .waitDuration(Duration.ofMillis(100))
                .intervalFunction(io.github.resilience4j.core.IntervalFunction
                        .ofExponentialRandomBackoff(100, 1.5, 0.3))
                .build();

        RetryRegistry registry = RetryRegistry.ofDefaults();
        registry.addConfiguration("payment", paymentRetry);
        registry.addConfiguration("inventory", inventoryRetry);
        registry.addConfiguration("coupon", couponRetry);
        registry.addConfiguration("loyalty", couponRetry);

        return registry;
    }

    /**
     * Bulkhead registry for thread pool isolation.
     */
    @Bean
    public BulkheadRegistry bulkheadRegistry() {
        // Payment gateway bulkhead - limited concurrency
        BulkheadConfig paymentBulkhead = BulkheadConfig.custom()
                .maxConcurrentCalls(10)
                .maxWaitDuration(Duration.ofMillis(500))
                .build();

        // Inventory service bulkhead
        BulkheadConfig inventoryBulkhead = BulkheadConfig.custom()
                .maxConcurrentCalls(20)
                .maxWaitDuration(Duration.ofMillis(300))
                .build();

        // Coupon/Loyalty service bulkhead
        BulkheadConfig couponBulkhead = BulkheadConfig.custom()
                .maxConcurrentCalls(15)
                .maxWaitDuration(Duration.ofMillis(200))
                .build();

        BulkheadRegistry registry = BulkheadRegistry.ofDefaults();
        registry.addConfiguration("payment", paymentBulkhead);
        registry.addConfiguration("inventory", inventoryBulkhead);
        registry.addConfiguration("coupon", couponBulkhead);
        registry.addConfiguration("loyalty", couponBulkhead);

        return registry;
    }

    /**
     * Time limiter registry for timeout control.
     */
    @Bean
    public TimeLimiterRegistry timeLimiterRegistry() {
        // Payment gateway timeout
        TimeLimiterConfig paymentTimeout = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(3))
                .cancelRunningFuture(true)
                .build();

        // Inventory service timeout
        TimeLimiterConfig inventoryTimeout = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(2))
                .cancelRunningFuture(true)
                .build();

        // Coupon/Loyalty timeout
        TimeLimiterConfig couponTimeout = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(2))
                .cancelRunningFuture(true)
                .build();

        TimeLimiterRegistry registry = TimeLimiterRegistry.ofDefaults();
        registry.addConfiguration("payment", paymentTimeout);
        registry.addConfiguration("inventory", inventoryTimeout);
        registry.addConfiguration("coupon", couponTimeout);
        registry.addConfiguration("loyalty", couponTimeout);

        return registry;
    }
}
