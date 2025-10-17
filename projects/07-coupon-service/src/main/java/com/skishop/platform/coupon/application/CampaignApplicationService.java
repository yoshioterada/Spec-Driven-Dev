package com.skishop.platform.coupon.application;

import com.skishop.platform.coupon.domain.Campaign;
import com.skishop.platform.coupon.domain.CampaignStatus;
import com.skishop.platform.coupon.domain.RuleVersion;
import com.skishop.platform.coupon.dto.*;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEvent;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEventRepository;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxStatus;
import com.skishop.platform.coupon.repository.CampaignRepository;
import com.skishop.platform.coupon.repository.RuleVersionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class CampaignApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(CampaignApplicationService.class);
    private final CampaignRepository campaignRepository;
    private final RuleVersionRepository ruleVersionRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public CampaignApplicationService(CampaignRepository campaignRepository,
                                     RuleVersionRepository ruleVersionRepository,
                                     OutboxEventRepository outboxEventRepository,
                                     ObjectMapper objectMapper) {
        this.campaignRepository = campaignRepository;
        this.ruleVersionRepository = ruleVersionRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public CampaignDto createCampaign(CreateCampaignRequest request) {
        logger.info("Creating campaign: {}", request.name());
        
        Campaign campaign = new Campaign();
        campaign.setName(request.name());
        campaign.setType(request.type());
        campaign.setStartAt(request.startAt());
        campaign.setEndAt(request.endAt());
        campaign.setBudget(request.budget());
        campaign.setMaxRedemptions(request.maxRedemptions());
        campaign.setDescription(request.description());
        
        Campaign saved = campaignRepository.save(campaign);
        logger.info("Campaign created with ID: {}", saved.getId());
        
        return mapToDto(saved);
    }

    @Transactional(readOnly = true)
    public Page<CampaignDto> listCampaigns(CampaignStatus status, Pageable pageable) {
        logger.debug("Listing campaigns with status: {}", status);
        
        if (status != null) {
            return campaignRepository.findByStatus(status, pageable).map(this::mapToDto);
        } else {
            return campaignRepository.findAll(pageable).map(this::mapToDto);
        }
    }

    @Transactional(readOnly = true)
    public CampaignDto getCampaign(String id) {
        logger.debug("Getting campaign: {}", id);
        
        Campaign campaign = campaignRepository.findById(id)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + id));
        
        return mapToDto(campaign);
    }

    @Transactional
    public CampaignDto updateCampaign(String id, UpdateCampaignRequest request) {
        logger.info("Updating campaign: {}", id);
        
        Campaign campaign = campaignRepository.findById(id)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + id));
        
        if (request.name() != null) {
            campaign.setName(request.name());
        }
        if (request.budget() != null) {
            campaign.setBudget(request.budget());
        }
        if (request.maxRedemptions() != null) {
            campaign.setMaxRedemptions(request.maxRedemptions());
        }
        if (request.startAt() != null) {
            campaign.setStartAt(request.startAt());
        }
        if (request.endAt() != null) {
            campaign.setEndAt(request.endAt());
        }
        
        Campaign saved = campaignRepository.save(campaign);
        logger.info("Campaign updated: {}", id);
        
        return mapToDto(saved);
    }

    @Transactional
    public void activateCampaign(String id) {
        logger.info("Activating campaign: {}", id);
        
        Campaign campaign = campaignRepository.findById(id)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + id));
        
        campaign.setStatus(CampaignStatus.ACTIVE);
        campaignRepository.save(campaign);
        
        logger.info("Campaign activated: {}", id);
    }

    @Transactional
    public void deactivateCampaign(String id, String reason) {
        logger.info("Deactivating campaign: {} with reason: {}", id, reason);
        
        Campaign campaign = campaignRepository.findById(id)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + id));
        
        campaign.setStatus(CampaignStatus.DEACTIVATED);
        campaignRepository.save(campaign);
        
        logger.info("Campaign deactivated: {}", id);
    }

    @Transactional
    public RuleVersionDto publishRule(String campaignId, PublishRuleRequest request) {
        logger.info("Publishing rule for campaign: {}", campaignId);
        
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));
        
        // Get latest version number
        int latestVersion = ruleVersionRepository.findTopByCampaignIdOrderByVersionDesc(campaignId)
            .map(RuleVersion::getVersion)
            .orElse(0);
        
        RuleVersion ruleVersion = new RuleVersion();
        ruleVersion.setRuleId(campaignId);
        ruleVersion.setVersion(latestVersion + 1);
        ruleVersion.setDroolsDsl(request.ruleDsl());
        ruleVersion.setEffectiveFrom(request.effectiveFrom());
        ruleVersion.setEffectiveTo(request.effectiveTo());
        ruleVersion.setChecksum(generateChecksum(request.ruleDsl()));
        
        RuleVersion saved = ruleVersionRepository.save(ruleVersion);
        
        // Publish Campaign.Rule.Versioned event
        publishRuleVersionedEvent(saved, campaignId);
        
        logger.info("Rule published for campaign: {} with version: {}", campaignId, saved.getVersion());
        
        return new RuleVersionDto(
            saved.getId(),
            saved.getRuleId(),
            saved.getVersion(),
            saved.getEffectiveFrom(),
            saved.getEffectiveTo(),
            saved.getChecksum(),
            saved.getCreatedAt()
        );
    }

    @Transactional(readOnly = true)
    public CampaignMetricsDto getCampaignMetrics(String campaignId, String period) {
        logger.debug("Getting metrics for campaign: {}", campaignId);
        
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));
        
        // For now, return basic metrics. In production, this would aggregate from redemption ledger
        return new CampaignMetricsDto(
            campaign.getId(),
            0, // totalIssued - would query coupon repository
            campaign.getCurrentRedemptions(),
            0, // totalRevoked
            0, // totalExpired
            campaign.getBudgetConsumed(),
            campaign.getBudget().subtract(campaign.getBudgetConsumed()),
            period
        );
    }

    private void publishRuleVersionedEvent(RuleVersion ruleVersion, String campaignId) {
        try {
            var payload = objectMapper.writeValueAsString(Map.of(
                "ruleId", ruleVersion.getRuleId(),
                "version", ruleVersion.getVersion(),
                "checksum", ruleVersion.getChecksum(),
                "effectiveFrom", ruleVersion.getEffectiveFrom().toString(),
                "effectiveTo", ruleVersion.getEffectiveTo() != null ? ruleVersion.getEffectiveTo().toString() : null,
                "campaignId", campaignId
            ));
            
            OutboxEvent event = new OutboxEvent();
            event.setEventType("Campaign.Rule.Versioned");
            event.setPayload(payload);
            event.setStatus(OutboxStatus.PENDING);
            
            outboxEventRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to publish rule versioned event", e);
        }
    }

    private String generateChecksum(String content) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate checksum", e);
        }
    }

    private CampaignDto mapToDto(Campaign campaign) {
        return new CampaignDto(
            campaign.getId(),
            campaign.getName(),
            campaign.getType(),
            campaign.getStatus(),
            campaign.getStartAt(),
            campaign.getEndAt(),
            campaign.getBudget(),
            campaign.getBudgetConsumed(),
            campaign.getMaxRedemptions(),
            campaign.getCurrentRedemptions(),
            campaign.getDescription(),
            campaign.getCreatedBy(),
            campaign.getCreatedAt(),
            campaign.getUpdatedBy(),
            campaign.getUpdatedAt()
        );
    }
}
