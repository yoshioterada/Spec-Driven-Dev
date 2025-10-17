package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.ConsumedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;

/**
 * Repository for consumed event tracking and idempotent processing.
 */
@Repository
public interface ConsumedEventRepository extends JpaRepository<ConsumedEvent, String> {
    
    /**
     * Check if an event has already been consumed.
     *
     * @param eventId The event ID
     * @return true if event was already consumed
     */
    boolean existsByEventId(String eventId);
    
    /**
     * Delete consumed events older than the specified timestamp.
     * This cleanup query removes events outside the retention window (e.g., 30 days).
     *
     * @param before Timestamp before which events should be deleted
     * @return Number of records deleted
     */
    @Modifying
    @Query("DELETE FROM ConsumedEvent e WHERE e.consumedAt < :before")
    int deleteByConsumedAtBefore(Instant before);
}
