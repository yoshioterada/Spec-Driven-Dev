package com.skishop.platform.cart.repository;

import com.skishop.platform.cart.domain.OutboxEvent;
import com.skishop.platform.cart.domain.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository for OutboxEvent entities.
 */
@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    /**
     * Find pending outbox events ordered by creation time.
     */
    @Query("SELECT e FROM OutboxEvent e WHERE e.status = :status ORDER BY e.createdAt ASC")
    List<OutboxEvent> findByStatusOrderByCreatedAtAsc(@Param("status") OutboxStatus status);

    /**
     * Find events by aggregate ID for audit purposes.
     */
    @Query("SELECT e FROM OutboxEvent e WHERE e.aggregateId = :aggregateId ORDER BY e.occurredAt ASC")
    List<OutboxEvent> findByAggregateId(@Param("aggregateId") String aggregateId);
}
