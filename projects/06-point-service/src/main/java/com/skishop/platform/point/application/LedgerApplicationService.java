package com.skishop.platform.point.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.point.domain.model.*;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import com.skishop.platform.point.dto.AccrualRequest;
import com.skishop.platform.point.dto.LoyaltyBalanceDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class LedgerApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(LedgerApplicationService.class);
    
    private final PointsBalanceRepository balanceRepository;
    private final PointsJournalRepository journalRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public LedgerApplicationService(
            PointsBalanceRepository balanceRepository,
            PointsJournalRepository journalRepository,
            OutboxEventRepository outboxRepository,
            ObjectMapper objectMapper) {
        this.balanceRepository = balanceRepository;
        this.journalRepository = journalRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void accruePoints(String customerId, AccrualRequest request, String performedBy) {
        logger.info("Accruing {} points for customer {}", request.getPoints(), customerId);

        // Lock and get or create balance
        PointsBalance balance = balanceRepository.findByCustomerIdForUpdate(customerId)
                .orElseGet(() -> {
                    PointsBalance newBalance = new PointsBalance(customerId);
                    return balanceRepository.save(newBalance);
                });

        // Create journal entry
        String journalId = UlidCreator.getMonotonicUlid().toLowerCase();
        PointsJournal journal = new PointsJournal(
                journalId,
                customerId,
                JournalType.ACCRUAL,
                request.getPoints(),
                request.getReferenceId(),
                request.getReason()
        );
        journal.setPerformedBy(performedBy);
        journalRepository.save(journal);

        // Update balance
        balance.accruePoints(request.getPoints());
        balanceRepository.save(balance);

        // Create outbox event
        createAccrualEvent(journalId, customerId, request.getPoints(), balance.getAvailablePoints(), balance.getTier());

        logger.info("Successfully accrued {} points for customer {}, new balance: {}", 
                request.getPoints(), customerId, balance.getAvailablePoints());
    }

    @Transactional(readOnly = true)
    public Optional<LoyaltyBalanceDto> getBalance(String customerId) {
        return balanceRepository.findByCustomerId(customerId)
                .map(balance -> new LoyaltyBalanceDto(
                        balance.getCustomerId(),
                        balance.getAvailablePoints(),
                        balance.getReservedPoints(),
                        balance.getTier(),
                        balance.getUpdatedAt()
                ));
    }

    @Transactional(readOnly = true)
    public Page<PointsJournal> getJournal(String customerId, Pageable pageable) {
        return journalRepository.findByCustomerIdOrderByOccurredAtDesc(customerId, pageable);
    }

    private void createAccrualEvent(String journalId, String customerId, Long points, Long newBalance, TierLevel tier) {
        try {
            String eventId = UlidCreator.getMonotonicUlid().toLowerCase();
            Map<String, Object> payload = new HashMap<>();
            payload.put("journalId", journalId);
            payload.put("customerId", customerId);
            payload.put("points", points);
            payload.put("balance", newBalance);
            payload.put("tier", tier.name());
            
            String payloadJson = objectMapper.writeValueAsString(payload);
            OutboxEvent event = new OutboxEvent(eventId, "Loyalty.Points.Accrued", payloadJson);
            outboxRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to create outbox event", e);
            throw new RuntimeException("Failed to create outbox event", e);
        }
    }
}
