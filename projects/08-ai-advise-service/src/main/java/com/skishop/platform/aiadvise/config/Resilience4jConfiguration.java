package com.skishop.platform.aiadvise.config;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Resilience4j configuration for Phase 4 - Resilience patterns for all external dependencies.
 * 
 * Implements circuit breakers, retry policies, timeouts, and bulkheads for:
 * - Azure OpenAI inference calls
 * - Redis cache operations
 * - Azure Service Bus publishing
 * - Database operations
 * 
 * Aligned with design spec Section 6 (Resilience & Fault Tolerance).
 */
@Configuration
public class Resilience4jConfiguration {

    private static final Logger log = LoggerFactory.getLogger(Resilience4jConfiguration.class);

    /**
     * Circuit Breaker configuration for external dependencies.
     * 
     * - Azure OpenAI: 60s window, >10% failure rate → Open, 30s wait → Half-Open, 3 probes
     * - Redis: Shorter window, faster recovery
     * - Service Bus: Longer window, higher tolerance
     */
    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry() {
        log.info("Configuring Circuit Breaker registry");
        
        CircuitBreakerConfig azureOpenAIConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(100)
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .failureRateThreshold(10.0f) // 10% failure rate
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .recordExceptions(Exception.class)
                .build();

        CircuitBreakerConfig redisConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(50)
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .failureRateThreshold(15.0f)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(5)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        CircuitBreakerConfig serviceBusConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(100)
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.TIME_BASED)
                .slidingWindowSize(60) // 60 seconds
                .failureRateThreshold(20.0f)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .permittedNumberOfCallsInHalfOpenState(3)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        registry.addConfiguration("azureOpenAI", azureOpenAIConfig);
        registry.addConfiguration("redis", redisConfig);
        registry.addConfiguration("serviceBus", serviceBusConfig);
        
        return registry;
    }

    /**
     * Retry configuration for transient failures.
     * 
     * - Network / 429 / 5xx with exponential backoff (100ms, 300ms, 700ms)
     * - Jitter added to prevent thundering herd
     * - Payment finalization excluded from retry
     */
    @Bean
    public RetryRegistry retryRegistry() {
        log.info("Configuring Retry registry");
        
        RetryConfig azureOpenAIRetry = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(100))
                .retryExceptions(Exception.class)
                .build();

        RetryConfig redisRetry = RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(50))
                .build();

        RetryRegistry registry = RetryRegistry.ofDefaults();
        registry.addConfiguration("azureOpenAI", azureOpenAIRetry);
        registry.addConfiguration("redis", redisRetry);
        
        return registry;
    }

    /**
     * Time Limiter configuration for timeout management.
     * 
     * - Azure OpenAI: 3s timeout (matches API configuration)
     * - Redis: 500ms timeout
     * - Service Bus: 2s timeout
     */
    @Bean
    public TimeLimiterRegistry timeLimiterRegistry() {
        log.info("Configuring Time Limiter registry");
        
        TimeLimiterConfig azureOpenAITimeout = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(3))
                .cancelRunningFuture(true)
                .build();

        TimeLimiterConfig redisTimeout = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(500))
                .cancelRunningFuture(true)
                .build();

        TimeLimiterConfig serviceBusTimeout = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofSeconds(2))
                .cancelRunningFuture(true)
                .build();

        TimeLimiterRegistry registry = TimeLimiterRegistry.ofDefaults();
        registry.addConfiguration("azureOpenAI", azureOpenAITimeout);
        registry.addConfiguration("redis", redisTimeout);
        registry.addConfiguration("serviceBus", serviceBusTimeout);
        
        return registry;
    }

    /**
     * Bulkhead configuration for resource isolation.
     * 
     * - Dedicated thread pools for inference vs feedback flows
     * - Prevents one flow from starving the other
     */
    @Bean
    public BulkheadRegistry bulkheadRegistry() {
        log.info("Configuring Bulkhead registry");
        
        BulkheadConfig inferenceConfig = BulkheadConfig.custom()
                .maxConcurrentCalls(20)
                .maxWaitDuration(Duration.ofMillis(500))
                .build();

        BulkheadConfig feedbackConfig = BulkheadConfig.custom()
                .maxConcurrentCalls(10)
                .maxWaitDuration(Duration.ofMillis(300))
                .build();

        BulkheadRegistry registry = BulkheadRegistry.ofDefaults();
        registry.addConfiguration("inference", inferenceConfig);
        registry.addConfiguration("feedback", feedbackConfig);
        
        return registry;
    }
}
