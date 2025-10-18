package com.skishop.platform.delivery.api.controller;

import com.skishop.platform.delivery.infrastructure.pickup.PickupCapacityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * REST controller for pickup location operations.
 * Provides pickup slot capacity and availability information.
 */
@RestController
@RequestMapping("/api/v1/pickup-locations")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Pickup Location Operations", description = "Pickup location availability APIs")
@ConditionalOnProperty(name = "delivery.features.pickup.enabled", havingValue = "true", matchIfMissing = true)
public class PickupLocationController {

    private final PickupCapacityService pickupCapacityService;

    /**
     * Get pickup slot availability for a location.
     * 
     * Spec reference: GET /api/v1/pickup-locations/{locationId}/availability
     * Purpose: Provide pickup slot capacity for BFF
     * 
     * @param locationId the pickup location ID
     * @param date the date to check availability (optional, defaults to today)
     * @return pickup slot availability projections
     */
    @GetMapping("/{locationId}/availability")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    @Operation(
        summary = "Get pickup availability", 
        description = "Provide pickup slot capacity for BFF (storefront/mobile apps)"
    )
    public ResponseEntity<Map<String, Object>> getPickupAvailability(
            @Parameter(description = "Pickup location ID") @PathVariable String locationId,
            @Parameter(description = "Date to check availability (ISO date format)") 
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        
        LocalDate queryDate = date != null ? date : LocalDate.now();
        log.info("Fetching pickup availability for location: {} on date: {}", locationId, queryDate);
        
        // Get available capacity from the capacity service
        int availableSlots = pickupCapacityService.getAvailableCapacity(locationId, queryDate);
        int totalCapacity = 50; // Default capacity per spec constraint
        
        // Build response with slot availability projections
        Map<String, Object> availability = new HashMap<>();
        availability.put("locationId", locationId);
        availability.put("date", queryDate.toString());
        availability.put("availableSlots", availableSlots);
        availability.put("totalCapacity", totalCapacity);
        availability.put("utilizationPercentage", Math.round((totalCapacity - availableSlots) * 100.0 / totalCapacity));
        availability.put("isAvailable", availableSlots > 0);
        
        // Add time slot projections (morning, afternoon, evening)
        availability.put("slots", buildTimeSlotProjections(locationId, queryDate, availableSlots));
        
        log.debug("Pickup availability for location {}: {} slots available out of {}", 
            locationId, availableSlots, totalCapacity);
        
        return ResponseEntity.ok(availability);
    }

    /**
     * Build time slot projections for the day.
     * This provides granular availability for different time windows.
     */
    private Map<String, Object> buildTimeSlotProjections(String locationId, LocalDate date, int totalAvailable) {
        Map<String, Object> slots = new HashMap<>();
        
        // Distribute available slots across time windows (simple heuristic)
        int morningSlots = totalAvailable / 3;
        int afternoonSlots = totalAvailable / 3;
        int eveningSlots = totalAvailable - morningSlots - afternoonSlots;
        
        slots.put("morning", Map.of(
            "window", "09:00-12:00",
            "startAt", LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 9, 0),
            "endAt", LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 12, 0),
            "availableSlots", morningSlots,
            "isAvailable", morningSlots > 0
        ));
        
        slots.put("afternoon", Map.of(
            "window", "12:00-17:00",
            "startAt", LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 12, 0),
            "endAt", LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 17, 0),
            "availableSlots", afternoonSlots,
            "isAvailable", afternoonSlots > 0
        ));
        
        slots.put("evening", Map.of(
            "window", "17:00-20:00",
            "startAt", LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 17, 0),
            "endAt", LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 20, 0),
            "availableSlots", eveningSlots,
            "isAvailable", eveningSlots > 0
        ));
        
        return slots;
    }
}
