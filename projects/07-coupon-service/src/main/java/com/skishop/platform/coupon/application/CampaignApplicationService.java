package com.skishop.platform.coupon.application;

import com.skishop.platform.coupon.domain.Campaign;
import com.skishop.platform.coupon.domain.CampaignStatus;
import com.skishop.platform.coupon.dto.CampaignDto;
import com.skishop.platform.coupon.dto.CreateCampaignRequest;
import com.skishop.platform.coupon.repository.CampaignRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CampaignApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(CampaignApplicationService.class);
    private final CampaignRepository campaignRepository;

    public CampaignApplicationService(CampaignRepository campaignRepository) {
        this.campaignRepository = campaignRepository;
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
