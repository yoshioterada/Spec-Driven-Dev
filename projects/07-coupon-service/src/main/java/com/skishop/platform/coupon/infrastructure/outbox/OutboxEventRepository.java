package com.skishop.platform.coupon.infrastructure.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    @Query(value = "SELECT * FROM coupon.outbox_event WHERE status = 'PENDING' ORDER BY occurred_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<OutboxEvent> findPendingEventsForProcessing(int limit);

    List<OutboxEvent> findByStatusAndOccurredAtBefore(OutboxStatus status, OffsetDateTime before);
}
