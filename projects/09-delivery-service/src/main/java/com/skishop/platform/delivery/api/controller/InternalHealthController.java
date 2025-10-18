package com.skishop.platform.delivery.api.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Internal health and diagnostics controller.
 */
@RestController
@RequestMapping("/internal/health")
public class InternalHealthController {

    @GetMapping
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
            "status", "UP",
            "service", "delivery-service",
            "timestamp", Instant.now()
        ));
    }

    @GetMapping("/outbox")
    public ResponseEntity<Map<String, Object>> outboxHealth() {
        return ResponseEntity.ok(Map.of(
            "status", "UP",
            "component", "outbox-dispatcher",
            "timestamp", Instant.now()
        ));
    }
}
