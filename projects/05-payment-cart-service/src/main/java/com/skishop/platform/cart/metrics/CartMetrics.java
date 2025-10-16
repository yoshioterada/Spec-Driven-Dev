package com.skishop.platform.cart.metrics;

import io.micrometer.core.instrument.*;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Custom metrics for Payment Cart Service.
 * Implements domain-specific KPIs and golden signals.
 */
@Component
public class CartMetrics {

    private final MeterRegistry registry;

    // Cart metrics
    private final Counter cartCreatedCounter;
    private final Counter cartAbandonedCounter;
    private final Counter cartCheckedOutCounter;
    private final Timer checkoutLatencyTimer;
    private final Timer cartOperationTimer;

    // Payment metrics
    private final Counter paymentAuthorizationAttempts;
    private final Counter paymentAuthorizationSuccesses;
    private final Counter paymentAuthorizationFailures;
    private final Timer paymentAuthorizationLatency;

    // Inventory metrics
    private final Counter inventoryReservationAttempts;
    private final Counter inventoryReservationSuccesses;
    private final Counter inventoryReservationFailures;

    // Saga metrics
    private final Counter sagaStartedCounter;
    private final Counter sagaCompletedCounter;
    private final Counter sagaFailedCounter;
    private final Counter sagaCompensatedCounter;
    private final AtomicLong activeSagasGauge;

    // Outbox metrics
    private final Counter outboxEventPublished;
    private final Counter outboxEventFailed;
    private final Gauge outboxDispatchLag;
    private final AtomicLong pendingOutboxEvents;

    // Multi-tender metrics
    private final Counter multiTenderCheckouts;
    private final Counter loyaltyPointsUsed;
    private final Counter giftCardUsed;

    // Recovery metrics
    private final Counter cartRecoveryAttempts;
    private final Counter cartRecoverySuccesses;
    private final Counter recoveryEmailsSent;

    public CartMetrics(MeterRegistry registry) {
        this.registry = registry;

        // Initialize cart metrics
        this.cartCreatedCounter = Counter.builder("cart.created")
                .description("Total carts created")
                .tag("service", "payment-cart")
                .register(registry);

        this.cartAbandonedCounter = Counter.builder("cart.abandoned")
                .description("Total carts abandoned")
                .tag("service", "payment-cart")
                .register(registry);

        this.cartCheckedOutCounter = Counter.builder("cart.checkedout")
                .description("Total carts checked out")
                .tag("service", "payment-cart")
                .register(registry);

        this.checkoutLatencyTimer = Timer.builder("cart.checkout.latency")
                .description("Checkout operation latency")
                .tag("service", "payment-cart")
                .publishPercentiles(0.50, 0.95, 0.99)
                .publishPercentileHistogram()
                .register(registry);

        this.cartOperationTimer = Timer.builder("cart.operation.latency")
                .description("Cart operation latency")
                .tag("service", "payment-cart")
                .publishPercentiles(0.50, 0.95, 0.99)
                .register(registry);

        // Initialize payment metrics
        this.paymentAuthorizationAttempts = Counter.builder("payment.authorization.attempts")
                .description("Payment authorization attempts")
                .tag("service", "payment-cart")
                .register(registry);

        this.paymentAuthorizationSuccesses = Counter.builder("payment.authorization.successes")
                .description("Successful payment authorizations")
                .tag("service", "payment-cart")
                .register(registry);

        this.paymentAuthorizationFailures = Counter.builder("payment.authorization.failures")
                .description("Failed payment authorizations")
                .tag("service", "payment-cart")
                .register(registry);

        this.paymentAuthorizationLatency = Timer.builder("payment.authorization.latency")
                .description("Payment authorization latency")
                .tag("service", "payment-cart")
                .publishPercentiles(0.50, 0.95, 0.99)
                .register(registry);

        // Initialize inventory metrics
        this.inventoryReservationAttempts = Counter.builder("inventory.reservation.attempts")
                .description("Inventory reservation attempts")
                .tag("service", "payment-cart")
                .register(registry);

        this.inventoryReservationSuccesses = Counter.builder("inventory.reservation.successes")
                .description("Successful inventory reservations")
                .tag("service", "payment-cart")
                .register(registry);

        this.inventoryReservationFailures = Counter.builder("inventory.reservation.failures")
                .description("Failed inventory reservations")
                .tag("service", "payment-cart")
                .register(registry);

        // Initialize saga metrics
        this.sagaStartedCounter = Counter.builder("cart.saga.started")
                .description("Checkout sagas started")
                .tag("service", "payment-cart")
                .register(registry);

        this.sagaCompletedCounter = Counter.builder("cart.saga.completed")
                .description("Checkout sagas completed")
                .tag("service", "payment-cart")
                .register(registry);

        this.sagaFailedCounter = Counter.builder("cart.saga.failed")
                .description("Checkout sagas failed")
                .tag("service", "payment-cart")
                .register(registry);

        this.sagaCompensatedCounter = Counter.builder("cart.saga.compensated")
                .description("Checkout sagas compensated")
                .tag("service", "payment-cart")
                .register(registry);

        this.activeSagasGauge = new AtomicLong(0);
        Gauge.builder("cart.saga.active", activeSagasGauge, AtomicLong::get)
                .description("Active checkout sagas")
                .tag("service", "payment-cart")
                .register(registry);

        // Initialize outbox metrics
        this.outboxEventPublished = Counter.builder("cart.event.published")
                .description("Outbox events published")
                .tag("service", "payment-cart")
                .register(registry);

        this.outboxEventFailed = Counter.builder("cart.event.failed")
                .description("Outbox events failed")
                .tag("service", "payment-cart")
                .register(registry);

        this.pendingOutboxEvents = new AtomicLong(0);
        this.outboxDispatchLag = Gauge.builder("cart.event.dispatch.lag.seconds", pendingOutboxEvents, AtomicLong::get)
                .description("Outbox dispatch lag in seconds")
                .tag("service", "payment-cart")
                .register(registry);

        // Initialize multi-tender metrics
        this.multiTenderCheckouts = Counter.builder("cart.checkout.multitender")
                .description("Multi-tender checkouts")
                .tag("service", "payment-cart")
                .register(registry);

        this.loyaltyPointsUsed = Counter.builder("cart.payment.loyalty.used")
                .description("Loyalty points used in checkout")
                .tag("service", "payment-cart")
                .register(registry);

        this.giftCardUsed = Counter.builder("cart.payment.giftcard.used")
                .description("Gift cards used in checkout")
                .tag("service", "payment-cart")
                .register(registry);

        // Initialize recovery metrics
        this.cartRecoveryAttempts = Counter.builder("cart.recovery.attempts")
                .description("Cart recovery attempts")
                .tag("service", "payment-cart")
                .register(registry);

        this.cartRecoverySuccesses = Counter.builder("cart.recovery.successes")
                .description("Successful cart recoveries")
                .tag("service", "payment-cart")
                .register(registry);

        this.recoveryEmailsSent = Counter.builder("cart.recovery.emails.sent")
                .description("Recovery emails sent")
                .tag("service", "payment-cart")
                .register(registry);
    }

    // Cart metrics methods
    public void recordCartCreated(String channel) {
        cartCreatedCounter.increment();
    }

    public void recordCartAbandoned(String userId) {
        cartAbandonedCounter.increment();
    }

    public void recordCartCheckedOut(String cartId) {
        cartCheckedOutCounter.increment();
    }

    public <T> T recordCheckoutLatency(String operation, java.util.function.Supplier<T> supplier) {
        return checkoutLatencyTimer.record(supplier);
    }

    public <T> T recordCartOperation(String operation, java.util.function.Supplier<T> supplier) {
        return cartOperationTimer.record(supplier);
    }

    // Payment metrics methods
    public void recordPaymentAuthorizationAttempt() {
        paymentAuthorizationAttempts.increment();
    }

    public void recordPaymentAuthorizationSuccess(Duration duration) {
        paymentAuthorizationSuccesses.increment();
        paymentAuthorizationLatency.record(duration);
    }

    public void recordPaymentAuthorizationFailure(String reason) {
        paymentAuthorizationFailures.increment();
    }

    // Inventory metrics methods
    public void recordInventoryReservationAttempt() {
        inventoryReservationAttempts.increment();
    }

    public void recordInventoryReservationSuccess() {
        inventoryReservationSuccesses.increment();
    }

    public void recordInventoryReservationFailure(String reason) {
        inventoryReservationFailures.increment();
    }

    // Saga metrics methods
    public void recordSagaStarted(String sagaId) {
        sagaStartedCounter.increment();
        activeSagasGauge.incrementAndGet();
    }

    public void recordSagaCompleted(String sagaId) {
        sagaCompletedCounter.increment();
        activeSagasGauge.decrementAndGet();
    }

    public void recordSagaFailed(String sagaId, String reason) {
        sagaFailedCounter.increment();
        activeSagasGauge.decrementAndGet();
    }

    public void recordSagaCompensated(String sagaId) {
        sagaCompensatedCounter.increment();
    }

    // Outbox metrics methods
    public void recordOutboxEventPublished(String eventType) {
        outboxEventPublished.increment();
    }

    public void recordOutboxEventFailed(String eventType, String reason) {
        outboxEventFailed.increment();
    }

    public void updatePendingOutboxEvents(long count) {
        pendingOutboxEvents.set(count);
    }

    // Multi-tender metrics methods
    public void recordMultiTenderCheckout(int paymentMethodCount) {
        multiTenderCheckouts.increment();
    }

    public void recordLoyaltyPointsUsed(double points) {
        loyaltyPointsUsed.increment();
    }

    public void recordGiftCardUsed(String cardNumber) {
        giftCardUsed.increment();
    }

    // Recovery metrics methods
    public void recordCartRecoveryAttempt(String cartId) {
        cartRecoveryAttempts.increment();
    }

    public void recordCartRecoverySuccess(String cartId) {
        cartRecoverySuccesses.increment();
    }

    public void recordRecoveryEmailSent(String cartId) {
        recoveryEmailsSent.increment();
    }
}
