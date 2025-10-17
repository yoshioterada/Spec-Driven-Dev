package com.skishop.platform.support.domain.repository;

import com.skishop.platform.support.domain.entity.OutboxEvent;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository interface for OutboxEvent entity.
 */
@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    /**
     * Find undispatched events with SKIP LOCKED to prevent contention.
     * This is used by the outbox dispatcher to process events in batches.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(value = "SELECT e FROM OutboxEvent e WHERE e.dispatchedAt IS NULL AND e.attempt < :maxAttempts ORDER BY e.createdAt ASC LIMIT :limit", nativeQuery = false)
    List<OutboxEvent> findUndispatchedEventsForUpdate(@Param("maxAttempts") int maxAttempts, @Param("limit") int limit);

    /**
     * Find events that have exceeded max attempts (for DLQ processing).
     */
    @Query("SELECT e FROM OutboxEvent e WHERE e.dispatchedAt IS NULL AND e.attempt >= :maxAttempts ORDER BY e.createdAt ASC")
    List<OutboxEvent> findDeadLetteredEvents(@Param("maxAttempts") int maxAttempts);
}
