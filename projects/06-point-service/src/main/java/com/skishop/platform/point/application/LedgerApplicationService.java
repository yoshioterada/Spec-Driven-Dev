package com.skishop.platform.point.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.point.domain.model.*;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import com.skishop.platform.point.domain.repository.PointsReservationRepository;
import com.skishop.platform.point.domain.service.LedgerDomainService;
import com.skishop.platform.point.dto.AccrualRequest;
import com.skishop.platform.point.dto.LoyaltyBalanceDto;
import com.skishop.platform.point.dto.RedemptionRequest;
import com.skishop.platform.point.dto.RedemptionTokenDto;
import com.skishop.platform.point.infrastructure.LoyaltyBalanceCacheService;
import com.skishop.platform.point.messaging.EventEnvelope;
import com.skishop.platform.point.messaging.EventEnvelopeBuilder;
import com.skishop.platform.point.observability.MetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class LedgerApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(LedgerApplicationService.class);
    
    private final PointsBalanceRepository balanceRepository;
    private final PointsJournalRepository journalRepository;
    private final OutboxEventRepository outboxRepository;
    private final PointsReservationRepository reservationRepository;
    private final ObjectMapper objectMapper;
    private final MetricsService metricsService;
    private final EventEnvelopeBuilder envelopeBuilder;
    private final LedgerDomainService ledgerDomainService;
    private final LoyaltyBalanceCacheService cacheService;

    public LedgerApplicationService(
            PointsBalanceRepository balanceRepository,
            PointsJournalRepository journalRepository,
            OutboxEventRepository outboxRepository,
            PointsReservationRepository reservationRepository,
            ObjectMapper objectMapper,
            MetricsService metricsService,
            EventEnvelopeBuilder envelopeBuilder,
            LedgerDomainService ledgerDomainService,
            LoyaltyBalanceCacheService cacheService) {
        this.balanceRepository = balanceRepository;
        this.journalRepository = journalRepository;
        this.outboxRepository = outboxRepository;
        this.reservationRepository = reservationRepository;
        this.objectMapper = objectMapper;
        this.metricsService = metricsService;
        this.envelopeBuilder = envelopeBuilder;
        this.ledgerDomainService = ledgerDomainService;
        this.cacheService = cacheService;
    }

    @Transactional
    public void accruePoints(String customerId, AccrualRequest request, String performedBy) {
        long startTime = System.currentTimeMillis();
        logger.info("Accruing {} points for customer {}", request.getPoints(), customerId);

        try {
            // Lock and get or create balance
            PointsBalance balance = balanceRepository.findByCustomerIdForUpdate(customerId)
                    .orElseGet(() -> {
                        PointsBalance newBalance = new PointsBalance(customerId);
                        return balanceRepository.save(newBalance);
                    });

            // Create journal entry with checksum chaining
            PointsJournal journal = ledgerDomainService.createJournalWithChecksum(
                    customerId,
                    JournalType.ACCRUAL,
                    request.getPoints(),
                    request.getReferenceId(),
                    request.getReason(),
                    performedBy
            );
            journalRepository.save(journal);

            // Record journal entry metric
            metricsService.recordJournalEntry("ACCRUAL");

            // Update balance
            balance.accruePoints(request.getPoints());
            balanceRepository.save(balance);

            // Create outbox event
            createAccrualEvent(journal.getId(), customerId, request.getPoints(), balance.getAvailablePoints(), balance.getTier());

            // Update cache after mutation
            LoyaltyBalanceDto balanceDto = new LoyaltyBalanceDto(
                    customerId,
                    balance.getAvailablePoints(),
                    balance.getReservedPoints(),
                    balance.getTier(),
                    balance.getUpdatedAt()
            );
            cacheService.updateAfterMutation(customerId, balanceDto);

            // Record success metric
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordAccrualLatency(duration, "success");

            logger.info("Successfully accrued {} points for customer {}, new balance: {}", 
                    request.getPoints(), customerId, balance.getAvailablePoints());
        } catch (Exception e) {
            // Record failure metric
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordAccrualLatency(duration, "failure");
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public Optional<LoyaltyBalanceDto> getBalance(String customerId) {
        long startTime = System.currentTimeMillis();
        
        try {
            // Try cache first
            Optional<LoyaltyBalanceDto> cached = cacheService.getBalance(customerId);
            if (cached.isPresent()) {
                Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
                metricsService.recordBalanceQueryLatency(duration);
                return cached;
            }
            
            // Fallback to database
            Optional<LoyaltyBalanceDto> fromDb = balanceRepository.findByCustomerId(customerId)
                    .map(balance -> {
                        LoyaltyBalanceDto dto = new LoyaltyBalanceDto(
                                balance.getCustomerId(),
                                balance.getAvailablePoints(),
                                balance.getReservedPoints(),
                                balance.getTier(),
                                balance.getUpdatedAt()
                        );
                        // Cache for next time
                        cacheService.cacheBalance(customerId, dto);
                        return dto;
                    });
            
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordBalanceQueryLatency(duration);
            
            return fromDb;
        } catch (Exception e) {
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordBalanceQueryLatency(duration);
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public Page<PointsJournal> getJournal(String customerId, Pageable pageable) {
        return journalRepository.findByCustomerIdOrderByOccurredAtDesc(customerId, pageable);
    }

    @Transactional(readOnly = true)
    public Optional<RedemptionTokenDto> getReservation(String reservationId) {
        return reservationRepository.findById(reservationId)
                .map(reservation -> new RedemptionTokenDto(
                    reservation.getId(),
                    reservation.getCustomerId(),
                    reservation.getPoints(),
                    reservation.getExpiresAt()
                ));
    }

    @Transactional
    public RedemptionTokenDto reservePoints(String customerId, RedemptionRequest request) {
        long startTime = System.currentTimeMillis();
        logger.info("Reserving {} points for customer {}", request.getPoints(), customerId);

        try {
            // Lock and get balance
            PointsBalance balance = balanceRepository.findByCustomerIdForUpdate(customerId)
                    .orElseThrow(() -> new IllegalStateException("Customer balance not found"));

            // Check if sufficient points available
            if (balance.getAvailablePoints() < request.getPoints()) {
                metricsService.recordReservationFailure("insufficient_points");
                throw new IllegalStateException("Insufficient points available");
            }

            // Create reservation
            String reservationId = UlidCreator.getMonotonicUlid().toLowerCase();
            OffsetDateTime expiresAt = OffsetDateTime.now().plusSeconds(request.getTtlSeconds());
            
            PointsReservation reservation = new PointsReservation(
                    reservationId, 
                    customerId, 
                    request.getPoints(), 
                    request.getCartId(), 
                    expiresAt
            );
            reservationRepository.save(reservation);

            // Reserve points in balance
            balance.reservePoints(request.getPoints());
            balanceRepository.save(balance);

            // Create outbox event
            createReservationEvent(reservationId, customerId, request.getPoints(), request.getCartId(), expiresAt);

            // Record success metric
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordRedemptionLatency(duration, "reserve", "success");

            logger.info("Successfully reserved {} points for customer {}, reservation ID: {}", 
                    request.getPoints(), customerId, reservationId);

            return new RedemptionTokenDto(reservationId, customerId, request.getPoints(), expiresAt);
        } catch (Exception e) {
            Duration duration = Duration.ofMillis(System.currentTimeMillis() - startTime);
            metricsService.recordRedemptionLatency(duration, "reserve", "failure");
            throw e;
        }
    }

    @Transactional
    public void releaseReservation(String reservationId, String reason) {
        logger.info("Releasing reservation {}, reason: {}", reservationId, reason);

        // Find and validate reservation
        PointsReservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new IllegalStateException("Reservation not found"));

        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            logger.warn("Reservation {} is not active, status: {}", reservationId, reservation.getStatus());
            return;
        }

        // Lock and get balance
        PointsBalance balance = balanceRepository.findByCustomerIdForUpdate(reservation.getCustomerId())
                .orElseThrow(() -> new IllegalStateException("Customer balance not found"));

        // Release points
        balance.releaseReservation(reservation.getPoints());
        balanceRepository.save(balance);

        // Update reservation status
        reservation.release(reason);
        reservationRepository.save(reservation);

        // Create outbox event
        createReservationReleaseEvent(reservationId, reservation.getCustomerId(), reservation.getPoints(), reason);

        logger.info("Successfully released reservation {}", reservationId);
    }

    @Transactional
    public void finalizeRedemption(String reservationId) {
        logger.info("Finalizing redemption for reservation {}", reservationId);

        // Find and validate reservation
        PointsReservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new IllegalStateException("Reservation not found"));

        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            throw new IllegalStateException("Reservation is not active");
        }

        // Lock and get balance
        PointsBalance balance = balanceRepository.findByCustomerIdForUpdate(reservation.getCustomerId())
                .orElseThrow(() -> new IllegalStateException("Customer balance not found"));

        // Create deduction journal entry with checksum chaining
        PointsJournal journal = ledgerDomainService.createJournalWithChecksum(
                reservation.getCustomerId(),
                JournalType.DEDUCTION,
                reservation.getPoints(),
                reservation.getId(),
                "Redemption finalized",
                "system"
        );
        journalRepository.save(journal);

        // Deduct reserved points (they stay reserved, we just record the deduction)
        // Reserved points are decremented when reservation is finalized
        reservation.finalizeReservation();
        reservationRepository.save(reservation);

        // Finalize redemption - decrement reserved points
        balance.finalizeRedemption(reservation.getPoints());
        balanceRepository.save(balance);

        // Create outbox event
        createDeductionEvent(journal.getId(), reservation.getCustomerId(), reservation.getPoints(), balance.getAvailablePoints(), balance.getTier());

        logger.info("Successfully finalized redemption for reservation {}", reservationId);
    }

    private void createAccrualEvent(String journalId, String customerId, Long points, Long newBalance, TierLevel tier) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("journalId", journalId);
            payload.put("customerId", customerId);
            payload.put("points", points);
            payload.put("balance", newBalance);
            payload.put("tier", tier.name());
            // Note: orderId should be added when available from context
            
            EventEnvelope envelope = envelopeBuilder.buildEnvelope("Loyalty.Points.Accrued", payload);
            String envelopeJson = envelopeBuilder.serializeEnvelope(envelope);
            
            OutboxEvent event = new OutboxEvent(
                envelope.getId(),
                envelope.getType(),
                envelopeJson,
                envelope.getCorrelationId(),
                envelope.getTraceId(),
                envelope.getProducer(),
                envelope.getSchemaVersion()
            );
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create outbox event", e);
            throw new RuntimeException("Failed to create outbox event", e);
        }
    }

    private void createReservationEvent(String reservationId, String customerId, Long points, String cartId, OffsetDateTime expiresAt) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("reservationId", reservationId);
            payload.put("customerId", customerId);
            payload.put("points", points);
            payload.put("cartId", cartId);
            payload.put("expiresAt", expiresAt.toString());
            
            EventEnvelope envelope = envelopeBuilder.buildEnvelope("Loyalty.Points.Reserved", payload);
            String envelopeJson = envelopeBuilder.serializeEnvelope(envelope);
            
            OutboxEvent event = new OutboxEvent(
                envelope.getId(),
                envelope.getType(),
                envelopeJson,
                envelope.getCorrelationId(),
                envelope.getTraceId(),
                envelope.getProducer(),
                envelope.getSchemaVersion()
            );
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create reservation outbox event", e);
            throw new RuntimeException("Failed to create reservation outbox event", e);
        }
    }

    private void createReservationReleaseEvent(String reservationId, String customerId, Long points, String reason) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("reservationId", reservationId);
            payload.put("customerId", customerId);
            payload.put("points", points);
            payload.put("reason", reason);
            
            EventEnvelope envelope = envelopeBuilder.buildEnvelope("Loyalty.Points.ReservationReleased", payload);
            String envelopeJson = envelopeBuilder.serializeEnvelope(envelope);
            
            OutboxEvent event = new OutboxEvent(
                envelope.getId(),
                envelope.getType(),
                envelopeJson,
                envelope.getCorrelationId(),
                envelope.getTraceId(),
                envelope.getProducer(),
                envelope.getSchemaVersion()
            );
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create reservation release outbox event", e);
            throw new RuntimeException("Failed to create reservation release outbox event", e);
        }
    }

    private void createDeductionEvent(String journalId, String customerId, Long points, Long newBalance, TierLevel tier) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("journalId", journalId);
            payload.put("customerId", customerId);
            payload.put("points", points);
            payload.put("balance", newBalance);
            payload.put("tier", tier.name());
            payload.put("reason", "Redemption finalized");
            
            EventEnvelope envelope = envelopeBuilder.buildEnvelope("Loyalty.Points.Deducted", payload);
            String envelopeJson = envelopeBuilder.serializeEnvelope(envelope);
            
            OutboxEvent event = new OutboxEvent(
                envelope.getId(),
                envelope.getType(),
                envelopeJson,
                envelope.getCorrelationId(),
                envelope.getTraceId(),
                envelope.getProducer(),
                envelope.getSchemaVersion()
            );
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create deduction outbox event", e);
            throw new RuntimeException("Failed to create deduction outbox event", e);
        }
    }
}
