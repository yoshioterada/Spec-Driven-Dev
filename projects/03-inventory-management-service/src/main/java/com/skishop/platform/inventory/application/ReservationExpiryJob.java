package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.domain.exception.ReservationNotFoundException;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReservationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReservationExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryJob.class);
    private static final int BATCH_SIZE = 50;
    private static final String EXPIRY_ACTOR_HASH = "system-expiry";

    private final ReservationRepository reservationRepository;
    private final ReservationApplicationService reservationApplicationService;
    private final MeterRegistry meterRegistry;

    public ReservationExpiryJob(
            ReservationRepository reservationRepository,
            ReservationApplicationService reservationApplicationService,
            MeterRegistry meterRegistry) {
        this.reservationRepository = reservationRepository;
        this.reservationApplicationService = reservationApplicationService;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${inventory.reservations.expiry-sweep-interval:PT1M}")
    public void expireReservations() {
        OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC);
        List<ReservationEntity> expired = reservationRepository.lockExpiredReservations(cutoff, BATCH_SIZE);
        if (expired.isEmpty()) {
            return;
        }
        log.debug("Expiring {} reservations past TTL", expired.size());
        expired.forEach(reservation -> {
            try {
                ReservationApplicationService.ReservationResult result = reservationApplicationService.expireReservation(
                        new ReservationApplicationService.ExpireReservationCommand(
                reservation.getId(), reservation.getCorrelationId(), EXPIRY_ACTOR_HASH));
                meterRegistry
                        .counter(
                                "inventory.reservation.ttl_expired.count",
                                Tags.of(
                                        "sku", reservation.getSku(),
                                        "warehouse", reservation.getWarehouseId()))
                        .increment(result.releasedQuantity());
            } catch (ReservationNotFoundException ex) {
                log.debug("Reservation already removed before expiry sweep. reservationId={}", reservation.getId());
            }
        });
    }
}
