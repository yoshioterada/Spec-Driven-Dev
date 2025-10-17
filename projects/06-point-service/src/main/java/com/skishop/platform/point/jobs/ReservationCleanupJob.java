package com.skishop.platform.point.jobs;

import com.skishop.platform.point.domain.model.PointsReservation;
import com.skishop.platform.point.domain.repository.PointsReservationRepository;
import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.observability.MetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Scheduled job for cleaning up expired reservations.
 * Runs every 5 minutes to release expired point reservations.
 * Per spec §2.1, §5.1, §7.2.3
 */
@Component
public class ReservationCleanupJob {

    private static final Logger logger = LoggerFactory.getLogger(ReservationCleanupJob.class);
    
    private final PointsReservationRepository reservationRepository;
    private final LedgerApplicationService ledgerService;
    private final MetricsService metricsService;

    public ReservationCleanupJob(
            PointsReservationRepository reservationRepository,
            LedgerApplicationService ledgerService,
            MetricsService metricsService) {
        this.reservationRepository = reservationRepository;
        this.ledgerService = ledgerService;
        this.metricsService = metricsService;
    }

    /**
     * Cleans up expired reservations every 5 minutes.
     */
    @Scheduled(fixedDelayString = "${loyalty.jobs.reservation-cleanup.interval:300000}")
    public void cleanupExpiredReservations() {
        long startTime = System.currentTimeMillis();
        String jobId = String.valueOf(System.currentTimeMillis());
        
        MDC.put("jobId", jobId);
        MDC.put("jobType", "reservation_cleanup");
        
        logger.info("Starting reservation cleanup job: {}", jobId);
        
        try {
            // Find expiring reservations
            List<PointsReservation> expiringReservations = 
                reservationRepository.findExpiringReservations(
                    com.skishop.platform.point.domain.model.ReservationStatus.ACTIVE, 
                    OffsetDateTime.now()
                );
            
            int releasedCount = 0;
            int failedCount = 0;
            
            for (PointsReservation reservation : expiringReservations) {
                try {
                    ledgerService.releaseReservation(
                        reservation.getId(), 
                        "Automatic cleanup - reservation expired"
                    );
                    releasedCount++;
                } catch (Exception e) {
                    logger.error("Failed to release reservation {}", reservation.getId(), e);
                    failedCount++;
                }
            }
            
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordExpirationJobDuration("reservation_cleanup", duration);
            
            logger.info("Completed reservation cleanup job: {}, released: {}, failed: {}, duration: {}ms", 
                jobId, releasedCount, failedCount, duration.toMillis());
        } catch (Exception e) {
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordExpirationJobDuration("reservation_cleanup_failed", duration);
            
            logger.error("Failed reservation cleanup job: {}", jobId, e);
        } finally {
            MDC.clear();
        }
    }
}
