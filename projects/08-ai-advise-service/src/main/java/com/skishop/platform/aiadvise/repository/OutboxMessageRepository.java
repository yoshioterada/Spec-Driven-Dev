package com.skishop.platform.aiadvise.repository;

import com.skishop.platform.aiadvise.domain.OutboxMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import java.util.List;

/**
 * Repository for OutboxMessage entity.
 */
@Repository
public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, String> {
    
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OutboxMessage o WHERE o.status = 'PENDING' AND o.retryCount < 5 ORDER BY o.createdAt")
    List<OutboxMessage> findPendingMessagesForProcessing();
    
    long countByStatus(String status);
}
