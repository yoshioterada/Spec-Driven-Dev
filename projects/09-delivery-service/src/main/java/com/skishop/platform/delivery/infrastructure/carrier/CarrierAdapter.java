package com.skishop.platform.delivery.infrastructure.carrier;

import com.skishop.platform.delivery.domain.entity.CarrierBooking;
import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Interface for carrier booking operations.
 * Implementations handle actual carrier API integrations.
 */
public interface CarrierAdapter {

    /**
     * Book a carrier label for shipment.
     *
     * @param shipmentId the shipment ID
     * @param fulfillmentChannel the fulfillment channel
     * @param carrierCode the carrier code
     * @return the carrier booking with tracking number
     */
    CarrierBooking bookLabel(String shipmentId, FulfillmentChannel fulfillmentChannel, String carrierCode);

    /**
     * Check if the adapter supports the given carrier.
     *
     * @param carrierCode the carrier code
     * @return true if supported
     */
    boolean supports(String carrierCode);
}
