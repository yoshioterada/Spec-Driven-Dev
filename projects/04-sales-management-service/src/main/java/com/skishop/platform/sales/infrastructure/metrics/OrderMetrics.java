package com.skishop.platform.sales.infrastructure.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Centralized metrics for order operations.
 * Implements golden signals and domain-specific KPIs.
 */
@Component
public class OrderMetrics {
    
    private final Counter orderCreatedCounter;
    private final Counter orderCompletedCounter;
    private final Counter orderCanceledCounter;
    private final Counter paymentFailureCounter;
    private final Counter inventoryReservationFailureCounter;
    private final Timer checkoutLatencyTimer;
    private final Timer sagaExecutionTimer;
    private final MeterRegistry registry;
    
    public OrderMetrics(MeterRegistry registry) {
        this.registry = registry;
        
        // Order lifecycle counters
        this.orderCreatedCounter = Counter.builder("order.created.total")
                .description("Total number of orders created")
                .tag("service", "sales-management")
                .register(registry);
        
        this.orderCompletedCounter = Counter.builder("order.completed.total")
                .description("Total number of orders completed")
                .tag("service", "sales-management")
                .register(registry);
        
        this.orderCanceledCounter = Counter.builder("order.canceled.total")
                .description("Total number of orders canceled")
                .tag("service", "sales-management")
                .register(registry);
        
        // Failure counters
        this.paymentFailureCounter = Counter.builder("payment.authorization.failure.total")
                .description("Total number of payment authorization failures")
                .tag("service", "sales-management")
                .register(registry);
        
        this.inventoryReservationFailureCounter = Counter.builder("inventory.reservation.failure.total")
                .description("Total number of inventory reservation failures")
                .tag("service", "sales-management")
                .register(registry);
        
        // Latency timers
        this.checkoutLatencyTimer = Timer.builder("order.checkout.latency")
                .description("Order checkout latency")
                .tag("service", "sales-management")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
        
        this.sagaExecutionTimer = Timer.builder("order.saga.execution.latency")
                .description("Order saga execution latency")
                .tag("service", "sales-management")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
    }
    
    public void recordOrderCreated() {
        orderCreatedCounter.increment();
    }
    
    public void recordOrderCompleted() {
        orderCompletedCounter.increment();
    }
    
    public void recordOrderCanceled() {
        orderCanceledCounter.increment();
    }
    
    public void recordPaymentFailure() {
        paymentFailureCounter.increment();
    }
    
    public void recordInventoryReservationFailure() {
        inventoryReservationFailureCounter.increment();
    }
    
    public Timer.Sample startCheckoutTimer() {
        return Timer.start(registry);
    }
    
    public void recordCheckoutLatency(Timer.Sample sample) {
        sample.stop(checkoutLatencyTimer);
    }
    
    public Timer.Sample startSagaTimer() {
        return Timer.start(registry);
    }
    
    public void recordSagaLatency(Timer.Sample sample) {
        sample.stop(sagaExecutionTimer);
    }
    
    public void recordOutboxEventPublished(String eventType) {
        Counter.builder("outbox.event.published.total")
                .description("Total outbox events published")
                .tag("event_type", eventType)
                .register(registry)
                .increment();
    }
    
    public void recordOutboxEventFailed(String eventType) {
        Counter.builder("outbox.event.failed.total")
                .description("Total outbox events failed")
                .tag("event_type", eventType)
                .register(registry)
                .increment();
    }
    
    public void recordIdempotencyDuplicate() {
        Counter.builder("order.idempotency.duplicate.total")
                .description("Total number of duplicate order creation requests detected via idempotency")
                .tag("service", "sales-management")
                .register(registry)
                .increment();
    }
    
    /**
     * Record compensation execution for observability.
     * Critical for tracking rollback telemetry per Spec §7.2.
     */
    public void recordCompensationExecuted(String reason) {
        Counter.builder("order.compensation.executed.total")
                .description("Total number of compensation workflows executed")
                .tag("service", "sales-management")
                .tag("reason", reason)
                .register(registry)
                .increment();
    }
    
    /**
     * Time compensation execution duration.
     */
    public Timer.Sample startCompensationTimer() {
        return Timer.start(registry);
    }
    
    /**
     * Record compensation latency.
     */
    public void recordCompensationLatency(Timer.Sample sample, String reason) {
        Timer timer = Timer.builder("order.compensation.latency")
                .description("Compensation workflow execution latency")
                .tag("service", "sales-management")
                .tag("reason", reason)
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
        sample.stop(timer);
    }
}
