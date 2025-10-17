package com.skishop.platform.delivery.domain.service;

import com.skishop.platform.delivery.api.dto.CreateShipmentRequest;
import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Domain service for routing logic and delivery calculations.
 * Applies heuristics for carrier selection and delivery date computation.
 */
@Service
@Slf4j
public class RoutingDomainService {

    /**
     * Calculate promised delivery date based on fulfillment channel and routing context.
     * 
     * @param request the shipment request
     * @return the calculated promised delivery instant
     */
    public Instant calculatePromisedDelivery(CreateShipmentRequest request) {
        log.debug("Calculating promised delivery for channel: {}", request.fulfillmentChannel());
        
        // Simple heuristic: add delivery duration based on channel
        Duration deliveryDuration = switch (request.fulfillmentChannel()) {
            case SHIP_TO_HOME -> Duration.ofDays(3); // 3 days for standard shipping
            case STORE_PICKUP -> Duration.ofHours(24); // Next day for store pickup
            case LOCKER_PICKUP -> Duration.ofHours(12); // Same day for locker
            case TUNING_DROP_OFF -> Duration.ofHours(48); // 2 days for tuning
        };
        
        Instant promisedDelivery = Instant.now().plus(deliveryDuration);
        log.debug("Calculated promised delivery: {}", promisedDelivery);
        
        return promisedDelivery;
    }

    /**
     * Select optimal carrier for the shipment.
     * For Phase 2, returns a mock sandbox carrier.
     * 
     * @param fulfillmentChannel the fulfillment channel
     * @return the selected carrier code
     */
    public String selectCarrier(FulfillmentChannel fulfillmentChannel) {
        // Sandbox carrier selection
        return switch (fulfillmentChannel) {
            case SHIP_TO_HOME -> "SANDBOX_CARRIER_A";
            case STORE_PICKUP -> "STORE_INTERNAL";
            case LOCKER_PICKUP -> "LOCKER_NETWORK";
            case TUNING_DROP_OFF -> "TUNING_SERVICE";
        };
    }

    /**
     * Determine if expedited shipping is needed based on promised delivery.
     * 
     * @param promisedDelivery the promised delivery time
     * @return true if expedited shipping is recommended
     */
    public boolean isExpeditedShippingNeeded(Instant promisedDelivery) {
        Duration timeUntilDelivery = Duration.between(Instant.now(), promisedDelivery);
        return timeUntilDelivery.toDays() < 2;
    }
}
