package com.skishop.platform.point.jobs;

import com.skishop.platform.point.application.ExpirationService;
import com.skishop.platform.point.observability.MetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Scheduled job for processing point expirations.
 * Runs daily at 2 AM to expire points and send notifications.
 * Per spec §2.1, §5.1, §7.2.3
 */
@Component
public class ExpirationProcessingJob {

    private static final Logger logger = LoggerFactory.getLogger(ExpirationProcessingJob.class);
    
    private final ExpirationService expirationService;
    private final MetricsService metricsService;

    public ExpirationProcessingJob(ExpirationService expirationService, MetricsService metricsService) {
        this.expirationService = expirationService;
        this.metricsService = metricsService;
    }

    /**
     * Processes expired points daily at 2 AM.
     * Records execution history via metrics.
     */
    @Scheduled(cron = "${loyalty.jobs.expiration.cron:0 0 2 * * *}")
    public void processExpirations() {
        long startTime = System.currentTimeMillis();
        String jobId = String.valueOf(System.currentTimeMillis());
        
        MDC.put("jobId", jobId);
        MDC.put("jobType", "expiration");
        
        logger.info("Starting point expiration processing job: {}", jobId);
        
        try {
            expirationService.processExpiredPoints();
            
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordExpirationJobDuration("process_expired", duration);
            
            logger.info("Completed point expiration processing job: {}, duration: {}ms", 
                jobId, duration.toMillis());
        } catch (Exception e) {
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordExpirationJobDuration("process_expired_failed", duration);
            
            logger.error("Failed point expiration processing job: {}", jobId, e);
            throw e;
        } finally {
            MDC.clear();
        }
    }

    /**
     * Sends expiration notifications daily at 10 AM.
     */
    @Scheduled(cron = "${loyalty.jobs.expiration-notification.cron:0 0 10 * * *}")
    public void sendExpirationNotifications() {
        long startTime = System.currentTimeMillis();
        String jobId = String.valueOf(System.currentTimeMillis());
        
        MDC.put("jobId", jobId);
        MDC.put("jobType", "expiration_notification");
        
        logger.info("Starting expiration notification job: {}", jobId);
        
        try {
            expirationService.notifyUpcomingExpirations();
            
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordExpirationJobDuration("send_notifications", duration);
            
            logger.info("Completed expiration notification job: {}, duration: {}ms", 
                jobId, duration.toMillis());
        } catch (Exception e) {
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordExpirationJobDuration("send_notifications_failed", duration);
            
            logger.error("Failed expiration notification job: {}", jobId, e);
            throw e;
        } finally {
            MDC.clear();
        }
    }
}
