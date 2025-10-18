package com.skishop.platform.delivery.api.controller;

import com.skishop.platform.delivery.api.dto.*;
import com.skishop.platform.delivery.application.pickup.PickupApplicationService;
import com.skishop.platform.delivery.domain.entity.Pickup;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

/**
 * REST controller for pickup operations.
 * Handles pickup reservation, check-in, completion, cancellation, and rescheduling.
 * Conditionally enabled via feature flag.
 */
@RestController
@RequestMapping("/api/v1/pickups")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Pickup Operations", description = "Pickup orchestration APIs")
@ConditionalOnProperty(name = "delivery.features.pickup.enabled", havingValue = "true", matchIfMissing = true)
public class PickupController {

    private final PickupApplicationService pickupApplicationService;

    /**
     * Reserve a pickup slot.
     */
    @PostMapping
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Reserve pickup", description = "Reserve a pickup slot at a location")
    public ResponseEntity<PickupResponse> reservePickup(@Valid @RequestBody ReservePickupRequest request) {
        log.info("Received reserve pickup request for shipment: {}", request.shipmentId());
        
        Pickup pickup = pickupApplicationService.reservePickup(request);
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Check in to a pickup (spec-compliant endpoint using shipmentId).
     */
    @PostMapping("/{shipmentId}/check-in")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Check in pickup", description = "Register customer arrival and validate pickup token")
    public ResponseEntity<PickupResponse> checkInPickup(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId,
            @Valid @RequestBody CheckInPickupRequest request) {
        
        log.info("Received check-in request for shipment: {}", shipmentId);
        
        // Get pickup by shipment ID, then check in
        Pickup pickup = pickupApplicationService.getPickupByShipmentId(shipmentId);
        pickup = pickupApplicationService.checkInPickup(pickup.getId(), request);
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.ok(response);
    }

    /**
     * Complete a pickup (spec-compliant endpoint using shipmentId).
     */
    @PostMapping("/{shipmentId}/complete")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Complete pickup", description = "Mark pickup as delivered with proof payload")
    public ResponseEntity<PickupResponse> completePickup(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId) {
        
        log.info("Received complete request for shipment: {}", shipmentId);
        
        // Get pickup by shipment ID, then complete
        Pickup pickup = pickupApplicationService.getPickupByShipmentId(shipmentId);
        pickup = pickupApplicationService.completePickup(pickup.getId());
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.ok(response);
    }

    /**
     * Reschedule a pickup (spec-compliant endpoint using shipmentId).
     */
    @PostMapping("/{shipmentId}/reschedule")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Reschedule pickup", description = "Request new pickup window within SLA constraints")
    public ResponseEntity<PickupResponse> reschedulePickup(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId,
            @RequestParam Instant newPickupTime) {
        
        log.info("Received reschedule request for shipment: {}", shipmentId);
        
        // Get pickup by shipment ID, then reschedule
        Pickup pickup = pickupApplicationService.getPickupByShipmentId(shipmentId);
        pickup = pickupApplicationService.reschedulePickup(pickup.getId(), newPickupTime);
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.accepted().body(response);
    }

    // Additional operational endpoints (not in spec but useful for operations)

    /**
     * Cancel a pickup (operational endpoint).
     */
    @PostMapping("/{pickupId}/cancel")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    @Operation(summary = "Cancel pickup", description = "Cancel a pickup reservation")
    public ResponseEntity<PickupResponse> cancelPickup(
            @Parameter(description = "Pickup ID") @PathVariable String pickupId) {
        
        log.info("Received cancel request for pickup: {}", pickupId);
        
        Pickup pickup = pickupApplicationService.cancelPickup(pickupId);
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.ok(response);
    }

    /**
     * Get pickup by ID.
     */
    @GetMapping("/{pickupId}")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    @Operation(summary = "Get pickup", description = "Retrieve pickup details by ID")
    public ResponseEntity<PickupResponse> getPickup(
            @Parameter(description = "Pickup ID") @PathVariable String pickupId) {
        
        log.info("Fetching pickup: {}", pickupId);
        
        Pickup pickup = pickupApplicationService.getPickup(pickupId);
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.ok(response);
    }

    /**
     * Get pickup by shipment ID.
     */
    @GetMapping("/by-shipment/{shipmentId}")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    @Operation(summary = "Get pickup by shipment", description = "Retrieve pickup details by shipment ID")
    public ResponseEntity<PickupResponse> getPickupByShipment(
            @Parameter(description = "Shipment ID") @PathVariable String shipmentId) {
        
        log.info("Fetching pickup for shipment: {}", shipmentId);
        
        Pickup pickup = pickupApplicationService.getPickupByShipmentId(shipmentId);
        PickupResponse response = toPickupResponse(pickup);
        
        return ResponseEntity.ok(response);
    }

    /**
     * Convert Pickup entity to PickupResponse DTO.
     */
    private PickupResponse toPickupResponse(Pickup pickup) {
        return PickupResponse.builder()
            .id(pickup.getId())
            .shipmentId(pickup.getShipmentId())
            .locationId(pickup.getLocationId())
            .locationType(pickup.getLocationType())
            .pickupTime(pickup.getPickupTime())
            .status(pickup.getStatus().name())
            .qrCode(pickup.getQrCode())
            .customerPhone(pickup.getCustomerPhone())
            .reservedAt(pickup.getReservedAt())
            .checkedInAt(pickup.getCheckedInAt())
            .completedAt(pickup.getCompletedAt())
            .build();
    }
}
