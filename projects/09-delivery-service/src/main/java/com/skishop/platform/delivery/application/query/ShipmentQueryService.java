package com.skishop.platform.delivery.application.query;

import com.skishop.platform.delivery.domain.entity.Shipment;
import com.skishop.platform.delivery.domain.entity.ShipmentEvent;
import com.skishop.platform.delivery.domain.repository.ShipmentRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Application service for shipment query operations.
 * Provides read-only access to shipment data.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class ShipmentQueryService {

    private final ShipmentRepository shipmentRepository;
    private final ShipmentEventRepository shipmentEventRepository;

    /**
     * Get shipment by ID.
     * 
     * @param shipmentId the shipment ID
     * @return the shipment
     */
    public Shipment getShipment(String shipmentId) {
        log.debug("Fetching shipment: {}", shipmentId);
        return shipmentRepository.findById(shipmentId)
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + shipmentId));
    }

    /**
     * Get shipment by order ID.
     * 
     * @param orderId the order ID
     * @return the shipment
     */
    public Shipment getShipmentByOrderId(String orderId) {
        log.debug("Fetching shipment for order: {}", orderId);
        return shipmentRepository.findByOrderId(orderId)
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found for order: " + orderId));
    }

    /**
     * List all shipments with pagination.
     * 
     * @param pageable pagination parameters
     * @return page of shipments
     */
    public Page<Shipment> listShipments(Pageable pageable) {
        log.debug("Listing shipments with pagination: {}", pageable);
        return shipmentRepository.findAll(pageable);
    }

    /**
     * Get shipment event timeline.
     * 
     * @param shipmentId the shipment ID
     * @param pageable pagination parameters
     * @return page of shipment events
     */
    public Page<ShipmentEvent> getShipmentEvents(String shipmentId, Pageable pageable) {
        log.debug("Fetching events for shipment: {}", shipmentId);
        return shipmentEventRepository.findByShipmentIdOrderByOccurredAtDesc(shipmentId, pageable);
    }
}
