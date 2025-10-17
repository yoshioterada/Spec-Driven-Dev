package com.skishop.platform.coupon.controller.admin;

import com.skishop.platform.coupon.infrastructure.outbox.OutboxEventRepository;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/admin/v1/coupons")
@Tag(name = "Coupon Administration", description = "Admin APIs for coupon management")
public class AdminCouponController {

    private static final Logger logger = LoggerFactory.getLogger(AdminCouponController.class);

    private final CacheManager cacheManager;
    private final OutboxEventRepository outboxEventRepository;

    public AdminCouponController(CacheManager cacheManager,
                                OutboxEventRepository outboxEventRepository) {
        this.cacheManager = cacheManager;
        this.outboxEventRepository = outboxEventRepository;
    }

    @PostMapping("/rebuild-cache")
    @Operation(summary = "Rebuild cache", description = "Rebuilds the coupon rule cache")
    public ResponseEntity<Map<String, String>> rebuildCache(
            @RequestHeader(value = "X-Admin-Reason", required = false) String reason) {
        logger.info("Rebuilding cache, reason: {}", reason);
        
        // Clear all caches
        if (cacheManager != null) {
            cacheManager.getCacheNames().forEach(cacheName -> {
                var cache = cacheManager.getCache(cacheName);
                if (cache != null) {
                    cache.clear();
                    logger.info("Cleared cache: {}", cacheName);
                }
            });
        }
        
        return ResponseEntity.ok(Map.of("status", "success", "message", "Cache rebuilt"));
    }

    @PostMapping("/replay-outbox")
    @Operation(summary = "Replay outbox events", description = "Replays failed outbox events")
    public ResponseEntity<Map<String, Object>> replayOutbox(
            @RequestHeader(value = "X-Admin-Reason", required = false) String reason) {
        logger.info("Replaying failed outbox events, reason: {}", reason);
        
        var failedEvents = outboxEventRepository.findByStatusAndOccurredAtBefore(
            OutboxStatus.FAILED, 
            java.time.OffsetDateTime.now()
        );
        
        int count = 0;
        for (var event : failedEvents) {
            event.setStatus(OutboxStatus.PENDING);
            event.setRetryCount(0);
            event.setErrorMessage(null);
            outboxEventRepository.save(event);
            count++;
        }
        
        logger.info("Replayed {} failed events", count);
        
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "replayed", count,
            "message", "Failed events reset to pending"
        ));
    }

    @GetMapping("/health")
    @Operation(summary = "Health check", description = "Returns health status of coupon service")
    public ResponseEntity<Map<String, Object>> health() {
        long pendingEvents = outboxEventRepository.findPendingEventsForProcessing(100).size();
        
        return ResponseEntity.ok(Map.of(
            "status", "healthy",
            "pendingEvents", pendingEvents
        ));
    }
}
