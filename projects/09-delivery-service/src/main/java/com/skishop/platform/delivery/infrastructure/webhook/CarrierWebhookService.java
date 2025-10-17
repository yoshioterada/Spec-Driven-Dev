package com.skishop.platform.delivery.infrastructure.webhook;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.delivery.application.command.ShipmentApplicationService;
import com.skishop.platform.delivery.application.exception.ExceptionApplicationService;
import com.skishop.platform.delivery.domain.entity.CarrierWebhookLog;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import com.skishop.platform.delivery.domain.repository.CarrierWebhookLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class CarrierWebhookService {
    
    private final CarrierWebhookLogRepository webhookLogRepository;
    private final ShipmentApplicationService shipmentApplicationService;
    private final ExceptionApplicationService exceptionApplicationService;
    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;
    
    private static final Duration WEBHOOK_IDEMPOTENCY_TTL = Duration.ofHours(1);
    private static final String WEBHOOK_IDEMPOTENCY_PREFIX = "webhook:idempotency:";
    
    /**
     * Processes carrier webhook with idempotency check
     */
    @Transactional
    public void processWebhook(String webhookId, String carrierName, String eventType, 
                               Map<String, Object> payload, String signature, String keyId) {
        
        // Check if webhook was already processed (Redis idempotency)
        if (isWebhookAlreadyProcessed(webhookId)) {
            log.info("Webhook {} already processed, skipping", webhookId);
            return;
        }
        
        CarrierWebhookLog webhookLog = CarrierWebhookLog.builder()
            .webhookId(webhookId)
            .carrierName(carrierName)
            .eventType(eventType)
            .payload(payload)
            .signature(signature)
            .keyId(keyId)
            .processingStatus("RECEIVED")
            .build();
        
        try {
            // Extract tracking number and find shipment
            String trackingNumber = extractTrackingNumber(payload);
            webhookLog.setTrackingNumber(trackingNumber);
            
            // Extract carrier status
            String carrierStatus = extractCarrierStatus(payload);
            log.info("Processing webhook {} for tracking {}: carrier status = {}", 
                     webhookId, trackingNumber, carrierStatus);
            
            // Map carrier status to internal status
            ShipmentStatus internalStatus = mapCarrierStatusToInternal(carrierStatus, carrierName);
            
            if (internalStatus != null) {
                // Update shipment status (if tracking number exists)
                if (trackingNumber != null) {
                    updateShipmentFromWebhook(trackingNumber, internalStatus, carrierStatus, payload);
                    webhookLog.setProcessingStatus("PROCESSED");
                    webhookLog.setProcessedAt(LocalDateTime.now());
                } else {
                    log.warn("No tracking number in webhook {}, cannot update shipment", webhookId);
                    webhookLog.setProcessingStatus("FAILED");
                    webhookLog.setErrorMessage("No tracking number in payload");
                }
            } else {
                log.warn("Unknown carrier status '{}' for carrier {}", carrierStatus, carrierName);
                webhookLog.setProcessingStatus("PROCESSED"); // Don't fail on unknown statuses
                webhookLog.setProcessedAt(LocalDateTime.now());
            }
            
            // Mark as processed in Redis
            markWebhookAsProcessed(webhookId);
            
        } catch (Exception e) {
            log.error("Error processing webhook {}", webhookId, e);
            webhookLog.setProcessingStatus("FAILED");
            webhookLog.setErrorMessage(e.getMessage());
            throw new RuntimeException("Webhook processing failed", e);
        } finally {
            webhookLogRepository.save(webhookLog);
        }
    }
    
    /**
     * Checks if webhook was already processed using Redis
     */
    private boolean isWebhookAlreadyProcessed(String webhookId) {
        String key = WEBHOOK_IDEMPOTENCY_PREFIX + webhookId;
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }
    
    /**
     * Marks webhook as processed in Redis with TTL
     */
    private void markWebhookAsProcessed(String webhookId) {
        String key = WEBHOOK_IDEMPOTENCY_PREFIX + webhookId;
        redisTemplate.opsForValue().set(key, "processed", WEBHOOK_IDEMPOTENCY_TTL);
    }
    
    /**
     * Extracts tracking number from webhook payload
     */
    private String extractTrackingNumber(Map<String, Object> payload) {
        // Try common field names
        Object tracking = payload.get("trackingNumber");
        if (tracking == null) {
            tracking = payload.get("tracking_number");
        }
        if (tracking == null) {
            tracking = payload.get("trackingId");
        }
        return tracking != null ? tracking.toString() : null;
    }
    
    /**
     * Extracts carrier status from webhook payload
     */
    private String extractCarrierStatus(Map<String, Object> payload) {
        Object status = payload.get("status");
        if (status == null) {
            status = payload.get("eventType");
        }
        if (status == null) {
            status = payload.get("statusCode");
        }
        return status != null ? status.toString().toUpperCase() : "UNKNOWN";
    }
    
    /**
     * Maps carrier-specific status to internal ShipmentStatus
     * Supports: FedEx, UPS, DHL, USPS, Sagawa Express, Yamato Transport
     */
    private ShipmentStatus mapCarrierStatusToInternal(String carrierStatus, String carrierName) {
        // Handle carrier-specific status mappings first
        if ("SAGAWA".equalsIgnoreCase(carrierName) || "SAGAWA_EXPRESS".equalsIgnoreCase(carrierName)) {
            return mapSagawaStatus(carrierStatus);
        } else if ("YAMATO".equalsIgnoreCase(carrierName) || "YAMATO_TRANSPORT".equalsIgnoreCase(carrierName)) {
            return mapYamatoStatus(carrierStatus);
        }
        
        // Normalize common carrier statuses for FedEx, UPS, DHL, USPS
        return switch (carrierStatus) {
            case "PICKED_UP", "PICKUP", "COLLECTED" -> ShipmentStatus.PICKED;
            case "IN_TRANSIT", "IN TRANSIT", "TRANSIT" -> ShipmentStatus.IN_TRANSIT;
            case "OUT_FOR_DELIVERY", "OUT FOR DELIVERY" -> ShipmentStatus.OUT_FOR_DELIVERY;
            case "DELIVERED", "DELIVERY_COMPLETE" -> ShipmentStatus.DELIVERED;
            case "DELIVERY_EXCEPTION", "EXCEPTION", "FAILED" -> ShipmentStatus.EXCEPTION;
            case "RETURNED", "RETURN_TO_SENDER" -> ShipmentStatus.CANCELLED;
            default -> {
                log.warn("Unknown carrier status: {} for carrier {}", carrierStatus, carrierName);
                yield null;
            }
        };
    }
    
    /**
     * Maps Sagawa Express specific statuses to internal ShipmentStatus
     */
    private ShipmentStatus mapSagawaStatus(String sagawaStatus) {
        return switch (sagawaStatus) {
            // Sagawa Express specific statuses (Japanese carrier)
            case "集荷完了", "SHUKA_KANRYO", "PICKED_UP" -> ShipmentStatus.PICKED;
            case "輸送中", "YUSO_CHU", "IN_TRANSIT" -> ShipmentStatus.IN_TRANSIT;
            case "配達中", "HAITATSU_CHU", "OUT_FOR_DELIVERY" -> ShipmentStatus.OUT_FOR_DELIVERY;
            case "配達完了", "HAITATSU_KANRYO", "DELIVERED" -> ShipmentStatus.DELIVERED;
            case "持ち戻り", "MOCHIMODORI", "DELIVERY_EXCEPTION" -> ShipmentStatus.EXCEPTION;
            case "返品", "HENPIN", "RETURNED" -> ShipmentStatus.CANCELLED;
            default -> {
                log.warn("Unknown Sagawa Express status: {}", sagawaStatus);
                yield null;
            }
        };
    }
    
    /**
     * Maps Yamato Transport specific statuses to internal ShipmentStatus
     */
    private ShipmentStatus mapYamatoStatus(String yamatoStatus) {
        return switch (yamatoStatus) {
            // Yamato Transport (Kuroneko) specific statuses (Japanese carrier)
            case "荷物受付", "NIMOTSU_UKETSUKE", "PICKED_UP" -> ShipmentStatus.PICKED;
            case "発送", "HASSO", "IN_TRANSIT" -> ShipmentStatus.IN_TRANSIT;
            case "配達中", "HAITATSU_CHU", "OUT_FOR_DELIVERY" -> ShipmentStatus.OUT_FOR_DELIVERY;
            case "配達完了", "HAITATSU_KANRYO", "DELIVERED" -> ShipmentStatus.DELIVERED;
            case "不在持ち戻り", "FUZAI_MOCHIMODORI", "DELIVERY_EXCEPTION" -> ShipmentStatus.EXCEPTION;
            case "返送", "HENSO", "RETURNED" -> ShipmentStatus.CANCELLED;
            default -> {
                log.warn("Unknown Yamato Transport status: {}", yamatoStatus);
                yield null;
            }
        };
    }
    
    /**
     * Updates shipment status from webhook
     */
    private void updateShipmentFromWebhook(String trackingNumber, ShipmentStatus newStatus, 
                                           String carrierStatus, Map<String, Object> payload) {
        try {
            // Find shipment by tracking number (via query service)
            // For now, we'll log this - actual implementation would query shipment
            log.info("Updating shipment with tracking {} to status {}", trackingNumber, newStatus);
            
            // If status is EXCEPTION, raise an exception
            if (newStatus == ShipmentStatus.EXCEPTION) {
                String description = extractExceptionDescription(payload);
                // Would call: exceptionApplicationService.raiseException(shipmentId, ExceptionType.CARRIER_ERROR, description);
                log.info("Would raise exception for shipment: {}", description);
            }
            
            // Update shipment status
            // Would call: shipmentApplicationService.updateShipmentStatus(shipmentId, newStatus);
            
        } catch (Exception e) {
            log.error("Error updating shipment from webhook", e);
            throw e;
        }
    }
    
    /**
     * Extracts exception description from webhook payload
     */
    private String extractExceptionDescription(Map<String, Object> payload) {
        Object desc = payload.get("description");
        if (desc == null) {
            desc = payload.get("message");
        }
        if (desc == null) {
            desc = payload.get("reason");
        }
        return desc != null ? desc.toString() : "Carrier reported delivery exception";
    }
}
