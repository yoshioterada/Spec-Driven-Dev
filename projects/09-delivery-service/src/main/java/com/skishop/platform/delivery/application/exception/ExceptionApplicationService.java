package com.skishop.platform.delivery.application.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.delivery.api.dto.RaiseExceptionRequest;
import com.skishop.platform.delivery.api.dto.ResolveExceptionRequest;
import com.skishop.platform.delivery.api.dto.ShipmentExceptionResponse;
import com.skishop.platform.delivery.domain.entity.OutboxMessage;
import com.skishop.platform.delivery.domain.entity.Shipment;
import com.skishop.platform.delivery.domain.entity.ShipmentEvent;
import com.skishop.platform.delivery.domain.entity.ShipmentException;
import com.skishop.platform.delivery.domain.enums.ExceptionSeverity;
import com.skishop.platform.delivery.domain.repository.OutboxMessageRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentEventRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentExceptionRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentRepository;
import com.skishop.platform.delivery.domain.service.ExceptionDomainService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Application service for shipment exception operations.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ExceptionApplicationService {

    private final ShipmentExceptionRepository exceptionRepository;
    private final ShipmentRepository shipmentRepository;
    private final ShipmentEventRepository eventRepository;
    private final OutboxMessageRepository outboxRepository;
    private final ExceptionDomainService exceptionDomainService;
    private final ObjectMapper objectMapper;

    /**
     * Raise a new shipment exception.
     */
    @Transactional
    public ShipmentExceptionResponse raiseException(String shipmentId, RaiseExceptionRequest request) {
        log.info("Raising exception for shipment {}: {}", shipmentId, request.exceptionType());

        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + shipmentId));

        ExceptionSeverity severity = exceptionDomainService.classifyException(request.exceptionType());

        // Use a reasonable default order value for compensation calculation
        // In production, this would come from the Order service
        BigDecimal orderValue = BigDecimal.valueOf(100.00);
        
        ExceptionDomainService.CompensationRecommendation compensation = 
                exceptionDomainService.recommendCompensation(request.exceptionType(), severity, orderValue);

        ShipmentException exception = ShipmentException.builder()
                .id(UlidCreator.getUlid().toString())
                .shipmentId(shipmentId)
                .exceptionType(request.exceptionType())
                .severity(severity)
                .description(request.description())
                .compensationType(compensation.type())
                .compensationAmount(compensation.amount())
                .status("OPEN")
                .raisedAt(Instant.now())
                .build();

        exception = exceptionRepository.save(exception);
        recordEvent(exception, "Fulfillment.Shipment.ExceptionRaised");
        publishExceptionEvent(exception, "Fulfillment.Shipment.ExceptionRaised");

        if (exceptionDomainService.requiresSupportEscalation(severity)) {
            log.warn("Exception {} requires support escalation (severity: {})", exception.getId(), severity);
        }

        return toResponse(exception);
    }

    @Transactional
    public ShipmentExceptionResponse resolveException(String exceptionId, ResolveExceptionRequest request) {
        log.info("Resolving exception {}", exceptionId);

        ShipmentException exception = exceptionRepository.findById(exceptionId)
                .orElseThrow(() -> new IllegalArgumentException("Exception not found: " + exceptionId));

        if ("RESOLVED".equals(exception.getStatus())) {
            throw new IllegalStateException("Exception already resolved: " + exceptionId);
        }

        exception.setStatus("RESOLVED");
        exception.setResolutionNotes(request.resolutionNotes());
        exception.setResolvedAt(Instant.now());
        exception = exceptionRepository.save(exception);

        recordEvent(exception, "Fulfillment.Shipment.ExceptionResolved");
        publishExceptionEvent(exception, "Fulfillment.Shipment.ExceptionResolved");

        return toResponse(exception);
    }

    @Transactional(readOnly = true)
    public ShipmentExceptionResponse getException(String exceptionId) {
        ShipmentException exception = exceptionRepository.findById(exceptionId)
                .orElseThrow(() -> new IllegalArgumentException("Exception not found: " + exceptionId));
        return toResponse(exception);
    }

    @Transactional(readOnly = true)
    public List<ShipmentExceptionResponse> listExceptions(String shipmentId) {
        return exceptionRepository.findByShipmentId(shipmentId)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    private void recordEvent(ShipmentException exception, String eventType) {
        try {
            String payload = objectMapper.writeValueAsString(exception);
            ShipmentEvent event = ShipmentEvent.builder()
                    .id(UlidCreator.getUlid().toString())
                    .shipmentId(exception.getShipmentId())
                    .eventType(eventType)
                    .payload(payload)
                    .occurredAt(Instant.now())
                    .build();
            eventRepository.save(event);
        } catch (Exception e) {
            log.error("Failed to record event for exception {}", exception.getId(), e);
        }
    }

    private void publishExceptionEvent(ShipmentException exception, String eventType) {
        try {
            String payload = objectMapper.writeValueAsString(exception);
            OutboxMessage outboxMessage = OutboxMessage.builder()
                    .id(UlidCreator.getUlid().toString())
                    .eventType(eventType)
                    .payload(payload)
                    .occurredAt(Instant.now())
                    .status("PENDING")
                    .build();
            outboxRepository.save(outboxMessage);
        } catch (Exception e) {
            log.error("Failed to publish exception event for {}", exception.getId(), e);
        }
    }

    private ShipmentExceptionResponse toResponse(ShipmentException exception) {
        return new ShipmentExceptionResponse(
                exception.getId(),
                exception.getShipmentId(),
                exception.getExceptionType(),
                exception.getSeverity(),
                exception.getDescription(),
                exception.getCompensationType(),
                exception.getCompensationAmount(),
                exception.getStatus(),
                exception.getResolutionNotes(),
                exception.getSupportCaseId(),
                exception.getRaisedAt(),
                exception.getResolvedAt()
        );
    }
}
