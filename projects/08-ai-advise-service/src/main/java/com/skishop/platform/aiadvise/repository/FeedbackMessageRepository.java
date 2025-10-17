package com.skishop.platform.aiadvise.repository;

import com.skishop.platform.aiadvise.domain.FeedbackMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Repository for FeedbackMessage entity.
 */
@Repository
public interface FeedbackMessageRepository extends JpaRepository<FeedbackMessage, String> {
    
    Page<FeedbackMessage> findByRecommendationIdOrderByCreatedAtDesc(String recommendationId, Pageable pageable);
    
    List<FeedbackMessage> findByActionRequiredTrueAndStaffReviewedFalse();
    
    long countBySentiment(FeedbackMessage.SentimentType sentiment);
    
    List<FeedbackMessage> findByCreatedAtAfter(Instant after);
}
