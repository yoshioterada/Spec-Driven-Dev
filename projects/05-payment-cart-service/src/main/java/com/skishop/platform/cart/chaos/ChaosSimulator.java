package com.skishop.platform.cart.chaos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Chaos engineering simulator for testing resilience patterns.
 * Simulates various failure scenarios like latency spikes, errors, and service outages.
 * 
 * IMPORTANT: Only enabled in development/test environments via profile activation.
 */
@Component
public class ChaosSimulator {

    private static final Logger logger = LoggerFactory.getLogger(ChaosSimulator.class);
    private static final Random random = new Random();

    private boolean enabled = false;
    private ChaosScenario activeScenario = ChaosScenario.NONE;

    /**
     * Enable chaos engineering.
     */
    public void enable() {
        this.enabled = true;
        logger.warn("Chaos engineering ENABLED - unexpected failures may occur");
    }

    /**
     * Disable chaos engineering.
     */
    public void disable() {
        this.enabled = false;
        this.activeScenario = ChaosScenario.NONE;
        logger.info("Chaos engineering DISABLED");
    }

    /**
     * Set active chaos scenario.
     */
    public void setScenario(ChaosScenario scenario) {
        this.activeScenario = scenario;
        logger.warn("Chaos scenario activated: {}", scenario);
    }

    /**
     * Inject chaos before payment authorization.
     */
    public void injectPaymentChaos() {
        if (!enabled) return;

        switch (activeScenario) {
            case PAYMENT_LATENCY_SPIKE:
                injectLatency(2000, 5000);
                break;
            case PAYMENT_RANDOM_FAILURES:
                if (random.nextDouble() < 0.3) { // 30% failure rate
                    throw new RuntimeException("Chaos: Payment gateway simulated failure");
                }
                break;
            case PAYMENT_TIMEOUT:
                injectLatency(10000, 15000);
                break;
        }
    }

    /**
     * Inject chaos before inventory reservation.
     */
    public void injectInventoryChaos() {
        if (!enabled) return;

        switch (activeScenario) {
            case INVENTORY_SERVICE_DOWN:
                throw new RuntimeException("Chaos: Inventory service simulated outage");
            case INVENTORY_SLOW_RESPONSE:
                injectLatency(3000, 6000);
                break;
            case INVENTORY_RANDOM_FAILURES:
                if (random.nextDouble() < 0.2) { // 20% failure rate
                    throw new RuntimeException("Chaos: Inventory reservation failed");
                }
                break;
        }
    }

    /**
     * Inject chaos before coupon validation.
     */
    public void injectCouponChaos() {
        if (!enabled) return;

        switch (activeScenario) {
            case COUPON_SERVICE_OUTAGE:
                throw new RuntimeException("Chaos: Coupon service unavailable");
            case COUPON_INTERMITTENT_FAILURES:
                if (random.nextDouble() < 0.15) { // 15% failure rate
                    throw new RuntimeException("Chaos: Coupon validation failed");
                }
                break;
        }
    }

    /**
     * Inject chaos before Service Bus publish.
     */
    public void injectServiceBusChaos() {
        if (!enabled) return;

        switch (activeScenario) {
            case SERVICE_BUS_DELAY:
                injectLatency(1000, 3000);
                break;
            case SERVICE_BUS_MESSAGE_LOSS:
                if (random.nextDouble() < 0.1) { // 10% message loss
                    throw new RuntimeException("Chaos: Service Bus message dropped");
                }
                break;
        }
    }

    /**
     * Inject latency.
     */
    private void injectLatency(int minMs, int maxMs) {
        try {
            int latency = minMs + random.nextInt(maxMs - minMs);
            logger.debug("Injecting {} ms latency", latency);
            TimeUnit.MILLISECONDS.sleep(latency);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Chaos scenarios enum.
     */
    public enum ChaosScenario {
        NONE,
        PAYMENT_LATENCY_SPIKE,
        PAYMENT_RANDOM_FAILURES,
        PAYMENT_TIMEOUT,
        INVENTORY_SERVICE_DOWN,
        INVENTORY_SLOW_RESPONSE,
        INVENTORY_RANDOM_FAILURES,
        COUPON_SERVICE_OUTAGE,
        COUPON_INTERMITTENT_FAILURES,
        SERVICE_BUS_DELAY,
        SERVICE_BUS_MESSAGE_LOSS
    }
}
