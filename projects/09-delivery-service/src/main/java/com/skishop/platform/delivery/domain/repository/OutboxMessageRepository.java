package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.OutboxMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Repository for OutboxMessage entities.
 */
@Repository
public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, String> {

    /**
     * Find pending outbox messages for processing.
     * 
     * @param limit maximum number of messages to fetch
     * @return list of pending messages
     */
    @Query(value = "SELECT * FROM outbox_message WHERE status = 'PENDING' AND (locked_at IS NULL OR locked_at < NOW() - INTERVAL '5 minutes') ORDER BY occurred_at LIMIT :limit", nativeQuery = true)
    List<OutboxMessage> findPendingMessages(int limit);

    /**
     * Find failed outbox messages within a time window.
     * Used for repair operations to replay failed events.
     * 
     * @param startTime beginning of time window
     * @param endTime end of time window
     * @return list of failed messages
     */
    @Query(value = "SELECT * FROM outbox_message WHERE status = 'FAILED' AND occurred_at BETWEEN :startTime AND :endTime ORDER BY occurred_at", nativeQuery = true)
    List<OutboxMessage> findFailedMessages(@Param("startTime") Instant startTime, @Param("endTime") Instant endTime);
}
