package com.skishop.platform.delivery.api.controller;

import com.skishop.platform.delivery.api.dto.RaiseExceptionRequest;
import com.skishop.platform.delivery.api.dto.ResolveExceptionRequest;
import com.skishop.platform.delivery.api.dto.ShipmentExceptionResponse;
import com.skishop.platform.delivery.application.exception.ExceptionApplicationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST controller for shipment exception management.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Slf4j
public class ExceptionController {

    private final ExceptionApplicationService exceptionApplicationService;

    /**
     * Raise a new shipment exception.
     */
    @PostMapping("/shipments/{shipmentId}/exceptions")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    public ResponseEntity<ShipmentExceptionResponse> raiseException(
            @PathVariable String shipmentId,
            @Valid @RequestBody RaiseExceptionRequest request) {
        log.info("POST /api/v1/shipments/{}/exceptions - Type: {}", shipmentId, request.exceptionType());
        ShipmentExceptionResponse response = exceptionApplicationService.raiseException(shipmentId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Get exception by ID.
     */
    @GetMapping("/exceptions/{id}")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    public ResponseEntity<ShipmentExceptionResponse> getException(@PathVariable String id) {
        log.info("GET /api/v1/exceptions/{}", id);
        ShipmentExceptionResponse response = exceptionApplicationService.getException(id);
        return ResponseEntity.ok(response);
    }

    /**
     * List exceptions for a shipment.
     */
    @GetMapping("/shipments/{shipmentId}/exceptions")
    @PreAuthorize("hasAuthority('SCOPE_delivery.read')")
    public ResponseEntity<List<ShipmentExceptionResponse>> listExceptions(@PathVariable String shipmentId) {
        log.info("GET /api/v1/shipments/{}/exceptions", shipmentId);
        List<ShipmentExceptionResponse> responses = exceptionApplicationService.listExceptions(shipmentId);
        return ResponseEntity.ok(responses);
    }

    /**
     * Resolve an exception.
     */
    @PostMapping("/exceptions/{id}/resolve")
    @PreAuthorize("hasAuthority('SCOPE_delivery.write')")
    public ResponseEntity<ShipmentExceptionResponse> resolveException(
            @PathVariable String id,
            @Valid @RequestBody ResolveExceptionRequest request) {
        log.info("POST /api/v1/exceptions/{}/resolve", id);
        ShipmentExceptionResponse response = exceptionApplicationService.resolveException(id, request);
        return ResponseEntity.ok(response);
    }
}
