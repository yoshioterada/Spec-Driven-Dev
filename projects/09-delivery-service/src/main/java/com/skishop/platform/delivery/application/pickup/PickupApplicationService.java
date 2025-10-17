package com.skishop.platform.delivery.application.pickup;

import com.skishop.platform.delivery.api.dto.CheckInPickupRequest;
import com.skishop.platform.delivery.api.dto.ReservePickupRequest;
import com.skishop.platform.delivery.domain.entity.Pickup;
import com.skishop.platform.delivery.domain.entity.Shipment;
import com.skishop.platform.delivery.domain.enums.PickupStatus;
import com.skishop.platform.delivery.domain.repository.PickupRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentRepository;
import com.skishop.platform.delivery.infrastructure.pickup.PickupCapacityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Application service for pickup orchestration.
 * Manages pickup lifecycle: reserve, check-in, complete, cancel, reschedule.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PickupApplicationService {

    private final PickupRepository pickupRepository;
    private final ShipmentRepository shipmentRepository;
    private final PickupCapacityService capacityService;

    /**
     * Reserve a pickup slot.
     */
    @Transactional
    public Pickup reservePickup(ReservePickupRequest request) {
        log.info("Reserving pickup for shipment: {} at location: {}", 
            request.shipmentId(), request.locationId());

        // Validate shipment exists
        Shipment shipment = shipmentRepository.findById(request.shipmentId())
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + request.shipmentId()));

        // Check if pickup already exists
        pickupRepository.findByShipmentId(request.shipmentId())
            .ifPresent(p -> {
                throw new IllegalStateException("Pickup already exists for shipment: " + request.shipmentId());
            });

        // Check capacity
        if (!capacityService.reserveSlot(request.locationId())) {
            throw new IllegalStateException("No capacity available at location: " + request.locationId());
        }

        try {
            // Create pickup
            Pickup pickup = Pickup.builder()
                .id(generateULID())
                .shipmentId(request.shipmentId())
                .locationId(request.locationId())
                .locationType(determineLocationType(request.locationId()))
                .pickupTime(request.pickupTime())
                .status(PickupStatus.RESERVED)
                .qrCode(generateQRCode(request.shipmentId()))
                .customerPhone(request.customerPhone())
                .specialInstructions(request.specialInstructions())
                .reservedAt(Instant.now())
                .build();

            Pickup savedPickup = pickupRepository.save(pickup);
            log.info("Pickup reserved: {} for shipment: {}", savedPickup.getId(), request.shipmentId());

            return savedPickup;
        } catch (Exception e) {
            // Rollback capacity reservation on failure
            capacityService.releaseSlot(request.locationId());
            throw e;
        }
    }

    /**
     * Check in to a pickup using QR code.
     */
    @Transactional
    public Pickup checkInPickup(String pickupId, CheckInPickupRequest request) {
        log.info("Checking in pickup: {} with QR code", pickupId);

        Pickup pickup = pickupRepository.findById(pickupId)
            .orElseThrow(() -> new IllegalArgumentException("Pickup not found: " + pickupId));

        // Validate QR code
        if (!request.qrCode().equals(pickup.getQrCode())) {
            throw new IllegalArgumentException("Invalid QR code");
        }

        pickup.checkIn(Instant.now());
        Pickup savedPickup = pickupRepository.save(pickup);

        log.info("Pickup checked in: {}", pickupId);
        return savedPickup;
    }

    /**
     * Complete a pickup.
     */
    @Transactional
    public Pickup completePickup(String pickupId) {
        log.info("Completing pickup: {}", pickupId);

        Pickup pickup = pickupRepository.findById(pickupId)
            .orElseThrow(() -> new IllegalArgumentException("Pickup not found: " + pickupId));

        pickup.complete(Instant.now());
        Pickup savedPickup = pickupRepository.save(pickup);

        // Release capacity
        capacityService.releaseSlot(pickup.getLocationId());

        log.info("Pickup completed: {}", pickupId);
        return savedPickup;
    }

    /**
     * Cancel a pickup.
     */
    @Transactional
    public Pickup cancelPickup(String pickupId) {
        log.info("Cancelling pickup: {}", pickupId);

        Pickup pickup = pickupRepository.findById(pickupId)
            .orElseThrow(() -> new IllegalArgumentException("Pickup not found: " + pickupId));

        pickup.cancel(Instant.now());
        Pickup savedPickup = pickupRepository.save(pickup);

        // Release capacity
        capacityService.releaseSlot(pickup.getLocationId());

        log.info("Pickup cancelled: {}", pickupId);
        return savedPickup;
    }

    /**
     * Reschedule a pickup.
     */
    @Transactional
    public Pickup reschedulePickup(String pickupId, Instant newPickupTime) {
        log.info("Rescheduling pickup: {} to {}", pickupId, newPickupTime);

        Pickup pickup = pickupRepository.findById(pickupId)
            .orElseThrow(() -> new IllegalArgumentException("Pickup not found: " + pickupId));

        if (pickup.getStatus() != PickupStatus.RESERVED) {
            throw new IllegalStateException("Can only reschedule reserved pickups");
        }

        pickup.setPickupTime(newPickupTime);
        Pickup savedPickup = pickupRepository.save(pickup);

        log.info("Pickup rescheduled: {}", pickupId);
        return savedPickup;
    }

    /**
     * Get pickup by ID.
     */
    @Transactional(readOnly = true)
    public Pickup getPickup(String pickupId) {
        return pickupRepository.findById(pickupId)
            .orElseThrow(() -> new IllegalArgumentException("Pickup not found: " + pickupId));
    }

    /**
     * Get pickup by shipment ID.
     */
    @Transactional(readOnly = true)
    public Pickup getPickupByShipmentId(String shipmentId) {
        return pickupRepository.findByShipmentId(shipmentId)
            .orElseThrow(() -> new IllegalArgumentException("Pickup not found for shipment: " + shipmentId));
    }

    /**
     * Determine location type based on location ID pattern.
     */
    private String determineLocationType(String locationId) {
        if (locationId.startsWith("LOCKER_")) {
            return "LOCKER";
        }
        return "STORE";
    }

    /**
     * Generate QR code for pickup.
     */
    private String generateQRCode(String shipmentId) {
        return "QR-" + shipmentId + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Generate ULID (placeholder using UUID).
     */
    private String generateULID() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 26);
    }
}
