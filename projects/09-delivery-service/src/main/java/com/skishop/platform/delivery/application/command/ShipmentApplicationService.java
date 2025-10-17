package com.skishop.platform.delivery.application.command;

import com.skishop.platform.delivery.domain.entity.*;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import com.skishop.platform.delivery.domain.repository.ShipmentRepository;
import com.skishop.platform.delivery.domain.repository.OutboxMessageRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentEventRepository;
import com.skishop.platform.delivery.domain.service.RoutingDomainService;
import com.skishop.platform.delivery.infrastructure.carrier.CarrierAdapter;
import com.skishop.platform.delivery.api.dto.CreateShipmentRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Application service for shipment command operations.
 * Coordinates shipment lifecycle commands with transactional consistency.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ShipmentApplicationService {

    private final ShipmentRepository shipmentRepository;
    private final OutboxMessageRepository outboxMessageRepository;
    private final ShipmentEventRepository shipmentEventRepository;
    private final RoutingDomainService routingDomainService;
    private final CarrierAdapter carrierAdapter;
    private final ObjectMapper objectMapper;

    /**
     * Create a new shipment from order request.
     * Implements transactional outbox pattern for reliable event publishing.
     * 
     * @param request the create shipment request
     * @return the created shipment
     */
    @Transactional
    public Shipment createShipment(CreateShipmentRequest request) {
        log.info("Creating shipment for order: {}", request.orderId());
        
        // Generate ULID for the shipment
        String shipmentId = generateULID();
        
        // Build shipment aggregate
        Shipment shipment = Shipment.builder()
            .id(shipmentId)
            .orderId(request.orderId())
            .status(ShipmentStatus.CREATED)
            .fulfillmentChannel(request.fulfillmentChannel())
            .promisedDelivery(request.promisedDelivery() != null 
                ? request.promisedDelivery() 
                : routingDomainService.calculatePromisedDelivery(request))
            .fraudHold(false)
            .build();
        
        // Add package items
        request.packages().forEach(pkg -> {
            PackageItem item = PackageItem.builder()
                .id(generateULID())
                .sku(pkg.sku())
                .quantity(pkg.quantity())
                .handlingNotes(pkg.handlingNotes())
                .build();
            shipment.addPackage(item);
        });
        
        // Persist shipment
        Shipment savedShipment = shipmentRepository.save(shipment);
        
        // Record shipment event
        recordShipmentEvent(savedShipment.getId(), "SHIPMENT_CREATED", savedShipment);
        
        // Enqueue outbox message for Fulfillment.Shipment.Created event
        enqueueOutboxMessage("Fulfillment.Shipment.Created", savedShipment);
        
        log.info("Shipment created successfully: {}", shipmentId);
        return savedShipment;
    }

    /**
     * Generate label for a shipment.
     * 
     * @param shipmentId the shipment ID
     * @return the updated shipment
     */
    @Transactional
    public Shipment generateLabel(String shipmentId) {
        log.info("Generating label for shipment: {}", shipmentId);
        
        Shipment shipment = shipmentRepository.findById(shipmentId)
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + shipmentId));
        
        // Select carrier and book label
        String carrierCode = routingDomainService.selectCarrier(shipment.getFulfillmentChannel());
        CarrierBooking booking = carrierAdapter.bookLabel(shipmentId, shipment.getFulfillmentChannel(), carrierCode);
        
        // Associate booking with shipment
        shipment.assignBooking(booking);
        
        // Update status to label generated
        shipment.advanceStatus(ShipmentStatus.LABEL_GENERATED, Instant.now());
        
        Shipment savedShipment = shipmentRepository.save(shipment);
        
        // Record event and enqueue outbox
        recordShipmentEvent(shipmentId, "LABEL_GENERATED", shipment);
        enqueueOutboxMessage("Fulfillment.Shipment.LabelGenerated", savedShipment);
        
        log.info("Label generated for shipment: {} with tracking: {}", shipmentId, booking.getTrackingNumber());
        return savedShipment;
    }

    /**
     * Update shipment status.
     * 
     * @param shipmentId the shipment ID
     * @param newStatus the new status
     * @return the updated shipment
     */
    @Transactional
    public Shipment updateShipmentStatus(String shipmentId, ShipmentStatus newStatus) {
        log.info("Updating shipment {} to status: {}", shipmentId, newStatus);
        
        Shipment shipment = shipmentRepository.findById(shipmentId)
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + shipmentId));
        
        shipment.advanceStatus(newStatus, Instant.now());
        Shipment savedShipment = shipmentRepository.save(shipment);
        
        // Record event
        recordShipmentEvent(shipmentId, "STATUS_UPDATED", savedShipment);
        
        return savedShipment;
    }

    /**
     * Record a shipment event for audit trail.
     */
    private void recordShipmentEvent(String shipmentId, String eventType, Object payload) {
        try {
            ShipmentEvent event = ShipmentEvent.builder()
                .id(generateULID())
                .shipmentId(shipmentId)
                .eventType(eventType)
                .payload(objectMapper.writeValueAsString(payload))
                .occurredAt(Instant.now())
                .build();
            shipmentEventRepository.save(event);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize event payload", e);
        }
    }

    /**
     * Enqueue an outbox message for async event publishing.
     */
    private void enqueueOutboxMessage(String eventType, Object payload) {
        try {
            OutboxMessage message = OutboxMessage.builder()
                .id(generateULID())
                .eventType(eventType)
                .payload(objectMapper.writeValueAsString(payload))
                .occurredAt(Instant.now())
                .status("PENDING")
                .build();
            outboxMessageRepository.save(message);
            log.debug("Outbox message enqueued: {} - {}", eventType, message.getId());
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize outbox message payload", e);
            throw new RuntimeException("Failed to enqueue outbox message", e);
        }
    }

    /**
     * Generate a ULID identifier.
     * For now, using UUID as a placeholder. In production, use proper ULID library.
     */
    private String generateULID() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 26);
    }
}
