package com.skishop.platform.delivery.infrastructure.pickup;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * Service for managing pickup location capacity using Redis.
 * Uses Lua scripts for atomic operations.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PickupCapacityService {

    private final RedisTemplate<String, String> redisTemplate;
    
    private static final String CAPACITY_KEY_PREFIX = "pickup:capacity:";
    private static final int DEFAULT_MAX_CAPACITY = 50;

    /**
     * Reserve a pickup slot at a location.
     * Returns true if capacity is available, false otherwise.
     */
    public boolean reserveSlot(String locationId) {
        String key = CAPACITY_KEY_PREFIX + locationId;
        
        // Lua script for atomic increment with capacity check
        String luaScript = 
            "local current = redis.call('GET', KEYS[1]) " +
            "if current == false then current = 0 else current = tonumber(current) end " +
            "local max = tonumber(ARGV[1]) " +
            "if current < max then " +
            "  redis.call('INCR', KEYS[1]) " +
            "  return 1 " +
            "else " +
            "  return 0 " +
            "end";
        
        RedisScript<Long> script = RedisScript.of(luaScript, Long.class);
        Long result = redisTemplate.execute(
            script, 
            Collections.singletonList(key), 
            String.valueOf(DEFAULT_MAX_CAPACITY)
        );
        
        boolean reserved = result != null && result == 1;
        if (reserved) {
            log.debug("Reserved pickup slot at location: {}", locationId);
        } else {
            log.warn("Failed to reserve pickup slot - capacity full at location: {}", locationId);
        }
        
        return reserved;
    }

    /**
     * Release a pickup slot at a location.
     */
    public void releaseSlot(String locationId) {
        String key = CAPACITY_KEY_PREFIX + locationId;
        
        // Lua script for atomic decrement with zero check
        String luaScript = 
            "local current = redis.call('GET', KEYS[1]) " +
            "if current ~= false and tonumber(current) > 0 then " +
            "  redis.call('DECR', KEYS[1]) " +
            "  return 1 " +
            "else " +
            "  return 0 " +
            "end";
        
        RedisScript<Long> script = RedisScript.of(luaScript, Long.class);
        Long result = redisTemplate.execute(script, Collections.singletonList(key));
        
        if (result != null && result == 1) {
            log.debug("Released pickup slot at location: {}", locationId);
        }
    }

    /**
     * Get current capacity usage for a location.
     */
    public int getCurrentCapacity(String locationId) {
        String key = CAPACITY_KEY_PREFIX + locationId;
        String value = redisTemplate.opsForValue().get(key);
        return value != null ? Integer.parseInt(value) : 0;
    }

    /**
     * Check if capacity is available at a location.
     */
    public boolean isCapacityAvailable(String locationId) {
        return getCurrentCapacity(locationId) < DEFAULT_MAX_CAPACITY;
    }

    /**
     * Get available capacity for a location on a specific date.
     * Returns the number of available slots.
     * 
     * @param locationId the pickup location ID
     * @param date the date to check (currently not used for daily capacity, but reserved for future per-day tracking)
     * @return number of available slots
     */
    public int getAvailableCapacity(String locationId, java.time.LocalDate date) {
        int currentUsage = getCurrentCapacity(locationId);
        int available = DEFAULT_MAX_CAPACITY - currentUsage;
        
        log.debug("Location {} has {} available slots (current usage: {})", 
            locationId, available, currentUsage);
        
        return Math.max(0, available);
    }
}
