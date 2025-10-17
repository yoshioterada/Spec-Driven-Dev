package com.skishop.platform.aiadvise.repository;

import com.skishop.platform.aiadvise.domain.BehaviorEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Repository for BehaviorEvent entity.
 */
@Repository
public interface BehaviorEventRepository extends JpaRepository<BehaviorEvent, String> {
    
    Page<BehaviorEvent> findByProfileIdOrderByOccurredAtDesc(String profileId, Pageable pageable);
    
    List<BehaviorEvent> findByProfileIdAndOccurredAtAfter(String profileId, Instant after);
}
