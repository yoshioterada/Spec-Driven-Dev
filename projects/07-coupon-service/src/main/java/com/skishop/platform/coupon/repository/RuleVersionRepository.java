package com.skishop.platform.coupon.repository;

import com.skishop.platform.coupon.domain.RuleVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface RuleVersionRepository extends JpaRepository<RuleVersion, String> {

    List<RuleVersion> findByCampaignIdOrderByVersionDesc(String campaignId);

    @Query("SELECT r FROM RuleVersion r WHERE r.ruleId = :ruleId AND r.effectiveFrom <= :now AND (r.effectiveTo IS NULL OR r.effectiveTo > :now) ORDER BY r.version DESC")
    Optional<RuleVersion> findActiveRule(@Param("ruleId") String ruleId, @Param("now") OffsetDateTime now);

    Optional<RuleVersion> findTopByRuleIdOrderByVersionDesc(String ruleId);
    
    default Optional<RuleVersion> findLatestVersionByCampaignId(String campaignId) {
        List<RuleVersion> versions = findByCampaignIdOrderByVersionDesc(campaignId);
        return versions.isEmpty() ? Optional.empty() : Optional.of(versions.get(0));
    }
}
