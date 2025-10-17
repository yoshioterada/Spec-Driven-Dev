package com.skishop.platform.aiadvise.repository;

import com.skishop.platform.aiadvise.domain.RecommendationResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Repository for RecommendationResult entity.
 */
@Repository
public interface RecommendationResultRepository extends JpaRepository<RecommendationResult, String> {
    
    Page<RecommendationResult> findByProfileIdOrderByGeneratedAtDesc(String profileId, Pageable pageable);
    
    List<RecommendationResult> findByProfileIdAndGeneratedAtAfter(String profileId, Instant after);
    
    long countByFallbackUsed(boolean fallbackUsed);
}
