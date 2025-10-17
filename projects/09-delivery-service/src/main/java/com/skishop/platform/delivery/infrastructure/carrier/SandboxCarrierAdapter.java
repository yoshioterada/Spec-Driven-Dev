package com.skishop.platform.delivery.infrastructure.carrier;

import com.skishop.platform.delivery.domain.entity.CarrierBooking;
import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Random;
import java.util.UUID;

/**
 * Sandbox carrier adapter for local development and testing.
 * Simulates carrier API interactions without making actual external calls.
 */
@Component
@Slf4j
@ConditionalOnProperty(name = "delivery.carrier.sandbox-mode", havingValue = "true", matchIfMissing = true)
public class SandboxCarrierAdapter implements CarrierAdapter {

    private final Random random = new Random();

    /**
     * Book a carrier label (sandbox simulation).
     *
     * @param shipmentId the shipment ID
     * @param fulfillmentChannel the fulfillment channel
     * @param carrierCode the carrier code
     * @return simulated carrier booking
     */
    @Override
    @CircuitBreaker(name = "carrier", fallbackMethod = "bookLabelFallback")
    @Retry(name = "carrier")
    public CarrierBooking bookLabel(String shipmentId, FulfillmentChannel fulfillmentChannel, String carrierCode) {
        log.info("SANDBOX: Booking carrier label for shipment: {} with carrier: {}", shipmentId, carrierCode);
        
        // Simulate API latency
        try {
            Thread.sleep(100 + random.nextInt(200)); // 100-300ms
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        
        // Generate mock tracking number
        String trackingNumber = generateTrackingNumber(carrierCode);
        
        // Calculate mock cost
        BigDecimal cost = calculateMockCost(fulfillmentChannel);
        
        CarrierBooking booking = CarrierBooking.builder()
            .id(generateULID())
            .carrierCode(carrierCode)
            .trackingNumber(trackingNumber)
            .cost(cost)
            .labelIssuedAt(Instant.now())
            .build();
        
        log.info("SANDBOX: Generated carrier booking - tracking: {}, cost: {}", trackingNumber, cost);
        return booking;
    }

    /**
     * Check if carrier is supported (sandbox supports all).
     */
    @Override
    public boolean supports(String carrierCode) {
        return carrierCode != null && carrierCode.startsWith("SANDBOX_");
    }

    /**
     * Fallback method for circuit breaker.
     */
    public CarrierBooking bookLabelFallback(String shipmentId, FulfillmentChannel fulfillmentChannel, 
                                           String carrierCode, Exception e) {
        log.error("SANDBOX: Carrier booking failed, using fallback. Error: {}", e.getMessage());
        
        // Return a fallback booking with "PENDING" status
        return CarrierBooking.builder()
            .id(generateULID())
            .carrierCode("FALLBACK_CARRIER")
            .trackingNumber("PENDING-" + shipmentId.substring(0, 8))
            .cost(BigDecimal.ZERO)
            .labelIssuedAt(Instant.now())
            .build();
    }

    /**
     * Generate mock tracking number.
     */
    private String generateTrackingNumber(String carrierCode) {
        String prefix = carrierCode.replace("SANDBOX_", "");
        long number = 1000000000L + random.nextInt(900000000);
        return prefix + "-" + number;
    }

    /**
     * Calculate mock shipping cost based on channel.
     */
    private BigDecimal calculateMockCost(FulfillmentChannel channel) {
        return switch (channel) {
            case SHIP_TO_HOME -> BigDecimal.valueOf(12.99);
            case STORE_PICKUP -> BigDecimal.ZERO;
            case LOCKER_PICKUP -> BigDecimal.valueOf(2.99);
            case TUNING_DROP_OFF -> BigDecimal.valueOf(5.00);
        };
    }

    /**
     * Generate ULID (placeholder using UUID).
     */
    private String generateULID() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 26);
    }
}
