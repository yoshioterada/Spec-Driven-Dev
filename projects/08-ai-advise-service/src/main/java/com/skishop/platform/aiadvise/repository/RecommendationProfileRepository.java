package com.skishop.platform.aiadvise.repository;

import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for RecommendationProfile entity.
 */
@Repository
public interface RecommendationProfileRepository extends JpaRepository<RecommendationProfile, String> {
    
    Optional<RecommendationProfile> findByCustomerHash(String customerHash);
    
    boolean existsByCustomerHash(String customerHash);
}
