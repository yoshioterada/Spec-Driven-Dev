package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import com.skishop.platform.aiadvise.domain.RecommendationResult;
import com.skishop.platform.aiadvise.dto.RecommendationProfileView;
import com.skishop.platform.aiadvise.repository.RecommendationProfileRepository;
import com.skishop.platform.aiadvise.repository.RecommendationResultRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Service for profile management and retrieval operations.
 */
@Service
public class ProfileManagementService {

    private static final Logger logger = LoggerFactory.getLogger(ProfileManagementService.class);

    private final RecommendationProfileRepository profileRepository;
    private final RecommendationResultRepository resultRepository;

    public ProfileManagementService(
            RecommendationProfileRepository profileRepository,
            RecommendationResultRepository resultRepository) {
        this.profileRepository = profileRepository;
        this.resultRepository = resultRepository;
    }

    /**
     * Get profile view with privacy-safe data for staff.
     */
    public RecommendationProfileView getProfileView(String customerHash, boolean includeHistory) {
        logger.debug("Retrieving profile view for customer hash: {}", customerHash);

        Optional<RecommendationProfile> profileOpt = profileRepository.findByCustomerHash(customerHash);
        if (profileOpt.isEmpty()) {
            logger.debug("Profile not found for customer hash: {}", customerHash);
            return null;
        }

        RecommendationProfile profile = profileOpt.get();

        // Get recent recommendation count
        int recentCount = 0;
        if (includeHistory) {
            Instant thirtyDaysAgo = Instant.now().minus(30, ChronoUnit.DAYS);
            List<RecommendationResult> recentResults = resultRepository.findByProfileIdAndGeneratedAtAfter(
                profile.getId(),
                thirtyDaysAgo
            );
            recentCount = recentResults.size();
        }

        // Redact customer hash for privacy - only show prefix
        String hashPrefix = customerHash.length() > 8 
            ? customerHash.substring(0, 8) + "..." 
            : customerHash;

        return new RecommendationProfileView(
            profile.getId(),
            hashPrefix,
            profile.getTier(),
            profile.getPreferenceWeights(),
            profile.getEmbeddingModel(),
            recentCount,
            profile.getUpdatedAt()
        );
    }
}
