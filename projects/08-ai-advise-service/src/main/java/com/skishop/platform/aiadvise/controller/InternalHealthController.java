package com.skishop.platform.aiadvise.controller;

import com.skishop.platform.aiadvise.repository.OutboxMessageRepository;
import com.skishop.platform.aiadvise.repository.RecommendationProfileRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * Internal health and admin endpoints for AI Advise Service.
 */
@RestController
@RequestMapping("/internal/health")
public class InternalHealthController {

    private final RecommendationProfileRepository profileRepository;
    private final OutboxMessageRepository outboxRepository;

    public InternalHealthController(
            RecommendationProfileRepository profileRepository,
            OutboxMessageRepository outboxRepository) {
        this.profileRepository = profileRepository;
        this.outboxRepository = outboxRepository;
    }

    @GetMapping("/profile-cache")
    public ResponseEntity<Map<String, Object>> getProfileCacheStatus() {
        Map<String, Object> status = new HashMap<>();
        
        long totalProfiles = profileRepository.count();
        long pendingOutbox = outboxRepository.countByStatus("PENDING");
        long failedOutbox = outboxRepository.countByStatus("FAILED");
        
        status.put("totalProfiles", totalProfiles);
        status.put("pendingOutboxMessages", pendingOutbox);
        status.put("failedOutboxMessages", failedOutbox);
        status.put("status", "UP");
        
        return ResponseEntity.ok(status);
    }
}
