package com.skishop.platform.delivery.infrastructure.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.delivery.api.dto.ShipmentResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * Redis-based cache service for shipment projections.
 * Provides low-latency reads for shipment status and details.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ShipmentCacheService {

    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;

    private static final String SHIPMENT_KEY_PREFIX = "shipment:";
    private static final Duration DEFAULT_TTL = Duration.ofSeconds(300); // 5 minutes

    /**
     * Cache a shipment projection.
     *
     * @param shipmentId the shipment ID
     * @param shipment the shipment response to cache
     */
    public void cacheShipment(String shipmentId, ShipmentResponse shipment) {
        try {
            String key = buildShipmentKey(shipmentId);
            String value = objectMapper.writeValueAsString(shipment);
            redisTemplate.opsForValue().set(key, value, DEFAULT_TTL);
            log.debug("Cached shipment projection: {}", shipmentId);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize shipment for caching: {}", shipmentId, e);
        }
    }

    /**
     * Get cached shipment projection.
     *
     * @param shipmentId the shipment ID
     * @return optional cached shipment response
     */
    public Optional<ShipmentResponse> getCachedShipment(String shipmentId) {
        try {
            String key = buildShipmentKey(shipmentId);
            String value = redisTemplate.opsForValue().get(key);
            
            if (value == null) {
                log.debug("Cache miss for shipment: {}", shipmentId);
                return Optional.empty();
            }
            
            ShipmentResponse shipment = objectMapper.readValue(value, ShipmentResponse.class);
            log.debug("Cache hit for shipment: {}", shipmentId);
            return Optional.of(shipment);
            
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize cached shipment: {}", shipmentId, e);
            return Optional.empty();
        }
    }

    /**
     * Invalidate cached shipment projection.
     *
     * @param shipmentId the shipment ID
     */
    public void invalidateShipment(String shipmentId) {
        String key = buildShipmentKey(shipmentId);
        redisTemplate.delete(key);
        log.debug("Invalidated cache for shipment: {}", shipmentId);
    }

    /**
     * Refresh shipment cache from database entity.
     * Used by repair utilities to rebuild projections.
     *
     * @param shipment the shipment entity from database
     */
    public void refreshShipmentCache(com.skishop.platform.delivery.domain.entity.Shipment shipment) {
        try {
            // Convert entity to response DTO
            ShipmentResponse response = ShipmentResponse.builder()
                .id(shipment.getId())
                .orderId(shipment.getOrderId())
                .status(shipment.getStatus())
                .fulfillmentChannel(shipment.getFulfillmentChannel())
                .promisedDelivery(shipment.getPromisedDelivery())
                .fraudHold(shipment.isFraudHold())
                .version(shipment.getVersion())
                .createdAt(shipment.getCreatedAt())
                .updatedAt(shipment.getUpdatedAt())
                .build();
            
            cacheShipment(shipment.getId(), response);
            log.debug("Refreshed cache for shipment: {}", shipment.getId());
        } catch (Exception e) {
            log.error("Failed to refresh cache for shipment: {}", shipment.getId(), e);
        }
    }

    /**
     * Check if cached shipment is consistent with database entity.
     * Used by repair utilities for reconciliation.
     *
     * @param shipment the shipment entity from database
     * @return true if cache is consistent, false otherwise
     */
    public boolean isConsistent(com.skishop.platform.delivery.domain.entity.Shipment shipment) {
        Optional<ShipmentResponse> cached = getCachedShipment(shipment.getId());
        
        if (cached.isEmpty()) {
            log.debug("No cache entry for shipment: {}", shipment.getId());
            return false;
        }
        
        ShipmentResponse cachedShipment = cached.get();
        
        // Check key fields for consistency
        boolean consistent = cachedShipment.status().equals(shipment.getStatus()) &&
                           cachedShipment.version() == shipment.getVersion();
        
        if (!consistent) {
            log.warn("Cache inconsistency detected for shipment: {}", shipment.getId());
        }
        
        return consistent;
    }

    /**
     * Build Redis key for shipment.
     */
    private String buildShipmentKey(String shipmentId) {
        return SHIPMENT_KEY_PREFIX + shipmentId;
    }
}
