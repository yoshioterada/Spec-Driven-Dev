package com.skishop.platform.delivery.infrastructure.messaging;

import com.skishop.platform.delivery.application.command.ShipmentApplicationService;
import com.skishop.platform.delivery.application.pickup.PickupApplicationService;
import com.skishop.platform.delivery.application.query.ShipmentQueryService;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import com.skishop.platform.delivery.domain.repository.ConsumedEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Event consumer for Payment.Payment.Captured events.
 * Handles payment confirmation and releases fraud holds.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "delivery.consumers.payment.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentCapturedEventConsumer extends EventConsumerBase {
    
    private final ShipmentApplicationService shipmentApplicationService;
    private final ShipmentQueryService shipmentQueryService;
    
    public PaymentCapturedEventConsumer(
            ConsumedEventRepository consumedEventRepository,
            ShipmentApplicationService shipmentApplicationService,
            ShipmentQueryService shipmentQueryService) {
        super(consumedEventRepository);
        this.shipmentApplicationService = shipmentApplicationService;
        this.shipmentQueryService = shipmentQueryService;
    }
    
    /**
     * Handle Payment.Payment.Captured event.
     * This event indicates that payment has been successfully captured.
     * 
     * @param eventId The unique event ID
     * @param paymentId The payment ID
     * @param orderId The associated order ID
     * @param correlationId Optional correlation ID for tracing
     */
    public void handlePaymentCaptured(String eventId, String paymentId, String orderId, String correlationId) {
        processEventIdempotently(eventId, "Payment.Payment.Captured", correlationId, () -> {
            log.info("Processing payment captured event: paymentId={}, orderId={}", paymentId, orderId);
            
            try {
                // Find shipment by order ID and update status to release fraud hold
                var shipment = shipmentQueryService.getShipmentByOrderId(orderId);
                if (shipment != null) {
                    // Update shipment status to LABEL_GENERATED (payment confirmed)
                    shipmentApplicationService.updateShipmentStatus(
                        shipment.getId(),
                        ShipmentStatus.LABEL_GENERATED
                    );
                    log.info("Released fraud hold for shipment: shipmentId={}, orderId={}", 
                        shipment.getId(), orderId);
                } else {
                    log.warn("No shipment found for order: orderId={}", orderId);
                }
            } catch (Exception e) {
                log.error("Failed to process payment captured event: paymentId={}, orderId={}", 
                    paymentId, orderId, e);
                throw e;
            }
        });
    }
}
