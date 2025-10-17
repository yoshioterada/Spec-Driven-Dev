package com.skishop.platform.delivery.api.controller;

import com.skishop.platform.delivery.api.dto.*;
import com.skishop.platform.delivery.application.command.ShipmentApplicationService;
import com.skishop.platform.delivery.domain.entity.*;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.stream.Collectors;

/**
 * REST controller for shipment command operations.
 * Handles shipment creation, label generation, and status updates.
 */
@RestController
@RequestMapping("/api/v1/shipments")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Shipment Commands", description = "Shipment command operations")
public class ShipmentCommandController {

    private final ShipmentApplicationService shipmentApplicationService;

    /**
     * Create a new shipment.
     * Supports idempotency via Idempotency-Key header.
     * 
     * @param request the create shipment request
     * @param idempotencyKey optional idempotency key
     * @return the created shipment response
     */
    @PostMapping
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Create shipment", description = "Create a new shipment from order request")
    public ResponseEntity<ShipmentResponse> createShipment(
            @Valid @RequestBody CreateShipmentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        
        log.info("Received create shipment request for order: {}", request.orderId());
        
        // TODO: Implement idempotency key checking in Phase 2
        
        Shipment shipment = shipmentApplicationService.createShipment(request);
        ShipmentResponse response = toShipmentResponse(shipment);
        
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Generate carrier label for a shipment.
     * 
     * @param shipmentId the shipment ID
     * @return the updated shipment response
     */
    @PostMapping("/{shipmentId}/labels")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Generate label", description = "Generate or refresh carrier label")
    public ResponseEntity<ShipmentResponse> generateLabel(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId) {
        
        log.info("Received label generation request for shipment: {}", shipmentId);
        
        Shipment shipment = shipmentApplicationService.generateLabel(shipmentId);
        ShipmentResponse response = toShipmentResponse(shipment);
        
        return ResponseEntity.accepted().body(response);
    }

    /**
     * Update shipment status.
     * 
     * @param shipmentId the shipment ID
     * @param status the new status
     * @return the updated shipment response
     */
    @PatchMapping("/{shipmentId}")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Update shipment", description = "Update shipment status or other mutable fields")
    public ResponseEntity<ShipmentResponse> updateShipment(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId,
            @RequestParam ShipmentStatus status) {
        
        log.info("Received update shipment request: {} -> {}", shipmentId, status);
        
        Shipment shipment = shipmentApplicationService.updateShipmentStatus(shipmentId, status);
        ShipmentResponse response = toShipmentResponse(shipment);
        
        return ResponseEntity.ok(response);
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
                .map(pkg -> PackageItemDto.builder()
                    .sku(pkg.getSku())
                    .quantity(pkg.getQuantity())
                    .handlingNotes(pkg.getHandlingNotes())
                    .build())
                .collect(Collectors.toList()))
            .booking(shipment.getBooking() != null ? toCarrierBookingDto(shipment.getBooking()) : null)
            .pickup(shipment.getPickup() != null ? toPickupWindowDto(shipment.getPickup()) : null)
            .createdAt(shipment.getCreatedAt())
            .updatedAt(shipment.getUpdatedAt())
            .version(shipment.getVersion())
            .build();
    }

    private CarrierBookingDto toCarrierBookingDto(CarrierBooking booking) {
        return CarrierBookingDto.builder()
            .id(booking.getId())
            .carrierCode(booking.getCarrierCode())
            .trackingNumber(booking.getTrackingNumber())
            .cost(booking.getCost())
            .labelIssuedAt(booking.getLabelIssuedAt())
            .handoffAt(booking.getHandoffAt())
            .build();
    }

    private PickupWindowDto toPickupWindowDto(PickupWindow pickup) {
        return PickupWindowDto.builder()
            .id(pickup.getId())
            .locationId(pickup.getLocationId())
            .startAt(pickup.getStartAt())
            .endAt(pickup.getEndAt())
            .reservedSlots(pickup.getReservedSlots())
            .build();
    }
}
