package com.skishop.platform.cart.scheduled;

import com.skishop.platform.cart.service.IdempotencyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job to cleanup expired idempotency records from database.
 * Runs hourly to remove records past their TTL.
 * 
 * Spec: §4 - Idempotency cleanup with fallback persistence
 */
@Component
@ConditionalOnProperty(value = "scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class IdempotencyCleanupJob {
    
    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJob.class);
    
    private final IdempotencyService idempotencyService;
    
    public IdempotencyCleanupJob(IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }
    
    /**
     * Cleanup expired idempotency records every hour.
     */
    @Scheduled(fixedRate = 3600000, initialDelay = 60000) // 1 hour, 1 minute initial delay
    public void cleanupExpiredIdempotencyRecords() {
        log.debug("Starting idempotency cleanup job");
        
        try {
            int deletedCount = idempotencyService.cleanupExpiredRecords();
            log.info("Idempotency cleanup completed: {} records deleted", deletedCount);
        } catch (Exception e) {
            log.error("Error during idempotency cleanup job", e);
        }
    }
}
