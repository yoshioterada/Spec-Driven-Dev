package com.skishop.platform.delivery.config;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.ThreadPoolBulkheadConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Bulkhead configuration for thread pool and semaphore isolation.
 * 
 * Prevents thread pool exhaustion by isolating external dependencies:
 * - Carrier API calls (thread pool bulkhead)
 * - Redis operations (semaphore bulkhead)
 * - Database queries (thread pool bulkhead)
 * - Webhook processing (thread pool bulkhead)
 * 
 * Thread pool bulkheads provide true isolation but consume more resources.
 * Semaphore bulkheads are lightweight but share thread pools.
 * 
 * @see <a href="https://resilience4j.readme.io/docs/bulkhead">Resilience4j Bulkhead</a>
 */
@Configuration
public class BulkheadConfiguration {

    /**
     * Carrier API thread pool bulkhead.
     * 
     * Configuration:
     * - Core pool size: 5 threads
     * - Max pool size: 10 threads
     * - Queue capacity: 20 requests
     * - Keep alive: 60 seconds
     * 
     * Rationale: Carrier APIs are slow (500-3000ms) and failures impact UX.
     * True thread isolation prevents carrier issues from blocking other operations.
     */
    @Bean
    public ThreadPoolBulkheadConfig carrierThreadPoolBulkheadConfig() {
        return ThreadPoolBulkheadConfig.custom()
                .coreThreadPoolSize(5)
                .maxThreadPoolSize(10)
                .queueCapacity(20)
                .keepAliveDuration(Duration.ofSeconds(60))
                .build();
    }

    /**
     * Redis semaphore bulkhead.
     * 
     * Configuration:
     * - Max concurrent calls: 50
     * - Max wait duration: 100ms
     * 
     * Rationale: Redis is fast (<10ms) and non-blocking.
     * Semaphore isolation sufficient; thread pool overhead unnecessary.
     */
    @Bean
    public BulkheadConfig redisBulkheadConfig() {
        return BulkheadConfig.custom()
                .maxConcurrentCalls(50)
                .maxWaitDuration(Duration.ofMillis(100))
                .build();
    }

    /**
     * Database thread pool bulkhead.
     * 
     * Configuration:
     * - Core pool size: 10 threads
     * - Max pool size: 30 threads
     * - Queue capacity: 50 requests
     * - Keep alive: 120 seconds
     * 
     * Rationale: Database is critical and shared across all operations.
     * Prevent exhaustion from slow queries or connection pool starvation.
     */
    @Bean
    public ThreadPoolBulkheadConfig databaseThreadPoolBulkheadConfig() {
        return ThreadPoolBulkheadConfig.custom()
                .coreThreadPoolSize(10)
                .maxThreadPoolSize(30)
                .queueCapacity(50)
                .keepAliveDuration(Duration.ofSeconds(120))
                .build();
    }

    /**
     * Webhook processing thread pool bulkhead.
     * 
     * Configuration:
     * - Core pool size: 3 threads
     * - Max pool size: 20 threads
     * - Queue capacity: 30 requests
     * - Keep alive: 30 seconds
     * 
     * Rationale: Webhooks are bursty (carrier status updates).
     * Isolated pool prevents webhook bursts from blocking shipment creation.
     */
    @Bean
    public ThreadPoolBulkheadConfig webhookThreadPoolBulkheadConfig() {
        return ThreadPoolBulkheadConfig.custom()
                .coreThreadPoolSize(3)
                .maxThreadPoolSize(20)
                .queueCapacity(30)
                .keepAliveDuration(Duration.ofSeconds(30))
                .build();
    }

    /**
     * Outbox dispatcher semaphore bulkhead.
     * 
     * Configuration:
     * - Max concurrent calls: 10
     * - Max wait duration: 50ms
     * 
     * Rationale: Outbox dispatcher runs on schedule (every 5 seconds).
     * Prevent overlapping executions from consuming threads.
     */
    @Bean
    public BulkheadConfig outboxBulkheadConfig() {
        return BulkheadConfig.custom()
                .maxConcurrentCalls(10)
                .maxWaitDuration(Duration.ofMillis(50))
                .build();
    }
}
