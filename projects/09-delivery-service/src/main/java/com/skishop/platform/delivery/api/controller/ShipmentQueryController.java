package com.skishop.platform.delivery.api.controller;

import com.skishop.platform.delivery.api.dto.ShipmentResponse;
import com.skishop.platform.delivery.application.query.ShipmentQueryService;
import com.skishop.platform.delivery.domain.entity.Shipment;
import com.skishop.platform.delivery.domain.entity.ShipmentEvent;
import com.skishop.platform.delivery.infrastructure.cache.ShipmentCacheService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;
import java.util.stream.Collectors;

/**
 * REST controller for shipment query operations.
 * Provides read-only access to shipment data.
 */
@RestController
@RequestMapping("/api/v1/shipments")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Shipment Queries", description = "Shipment query operations")
public class ShipmentQueryController {

    private final ShipmentQueryService shipmentQueryService;
    private final ShipmentCacheService shipmentCacheService;

    /**
     * Get shipment by ID.
     * 
     * @param shipmentId the shipment ID
     * @return the shipment response
     */
    @GetMapping("/{shipmentId}")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    @Operation(summary = "Get shipment", description = "Retrieve shipment details by ID")
    public ResponseEntity<ShipmentResponse> getShipment(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId) {
        
        log.info("Fetching shipment: {}", shipmentId);
        
        // Try cache first
        Optional<ShipmentResponse> cached = shipmentCacheService.getCachedShipment(shipmentId);
        if (cached.isPresent()) {
            return ResponseEntity.ok(cached.get());
        }
        
        // Cache miss - fetch from database
        Shipment shipment = shipmentQueryService.getShipment(shipmentId);
        ShipmentResponse response = toShipmentResponse(shipment);
        
        // Update cache
        shipmentCacheService.cacheShipment(shipmentId, response);
        
        return ResponseEntity.ok(response);
    }

    /**
     * List shipments with pagination.
     * 
     * @param pageable pagination parameters
     * @return page of shipment responses
     */
    @GetMapping
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    @Operation(summary = "List shipments", description = "List shipments with pagination")
    public ResponseEntity<Page<ShipmentResponse>> listShipments(Pageable pageable) {
        
        log.info("Listing shipments with pagination: {}", pageable);
        
        Page<Shipment> shipments = shipmentQueryService.listShipments(pageable);
        Page<ShipmentResponse> responses = shipments.map(this::toShipmentResponse);
        
        return ResponseEntity.ok(responses);
    }

    /**
     * Get shipment event timeline.
     * 
     * @param shipmentId the shipment ID
     * @param pageable pagination parameters
     * @return page of shipment events
     */
    @GetMapping("/{shipmentId}/events")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    @Operation(summary = "Get shipment events", description = "Retrieve shipment event timeline")
    public ResponseEntity<Page<ShipmentEvent>> getShipmentEvents(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId,
            Pageable pageable) {
        
        log.info("Fetching events for shipment: {}", shipmentId);
        
        Page<ShipmentEvent> events = shipmentQueryService.getShipmentEvents(shipmentId, pageable);
        
        return ResponseEntity.ok(events);
    }

    /**
     * Convert shipment entity to response DTO.
     */
    private ShipmentResponse toShipmentResponse(Shipment shipment) {
        return ShipmentResponse.builder()
            .id(shipment.getId())
            .orderId(shipment.getOrderId())
            .status(shipment.getStatus())
            .fulfillmentChannel(shipment.getFulfillmentChannel())
            .promisedDelivery(shipment.getPromisedDelivery())
            .fraudHold(shipment.isFraudHold())
            .packages(shipment.getPackages().stream()
                .map(pkg -> com.skishop.platform.delivery.api.dto.PackageItemDto.builder()
                    .sku(pkg.getSku())
                    .quantity(pkg.getQuantity())
                    .handlingNotes(pkg.getHandlingNotes())
                    .build())
                .collect(Collectors.toList()))
            .booking(shipment.getBooking() != null ? 
                com.skishop.platform.delivery.api.dto.CarrierBookingDto.builder()
                    .id(shipment.getBooking().getId())
                    .carrierCode(shipment.getBooking().getCarrierCode())
                    .trackingNumber(shipment.getBooking().getTrackingNumber())
                    .cost(shipment.getBooking().getCost())
                    .labelIssuedAt(shipment.getBooking().getLabelIssuedAt())
                    .handoffAt(shipment.getBooking().getHandoffAt())
                    .build() : null)
            .pickup(shipment.getPickup() != null ?
                com.skishop.platform.delivery.api.dto.PickupWindowDto.builder()
                    .id(shipment.getPickup().getId())
                    .locationId(shipment.getPickup().getLocationId())
                    .startAt(shipment.getPickup().getStartAt())
                    .endAt(shipment.getPickup().getEndAt())
                    .reservedSlots(shipment.getPickup().getReservedSlots())
                    .build() : null)
            .createdAt(shipment.getCreatedAt())
            .updatedAt(shipment.getUpdatedAt())
            .version(shipment.getVersion())
            .build();
    }
}
