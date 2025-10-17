package com.skishop.platform.coupon.domain;

import com.skishop.platform.coupon.repository.CampaignRepository;
import com.skishop.platform.coupon.repository.CouponRedemptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class BudgetDomainService {

    private static final Logger logger = LoggerFactory.getLogger(BudgetDomainService.class);

    private final CampaignRepository campaignRepository;
    private final CouponRedemptionRepository couponRedemptionRepository;

    public BudgetDomainService(CampaignRepository campaignRepository, 
                              CouponRedemptionRepository couponRedemptionRepository) {
        this.campaignRepository = campaignRepository;
        this.couponRedemptionRepository = couponRedemptionRepository;
    }

    @Transactional
    public boolean reserveBudget(String campaignId, BigDecimal amount) {
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));

        if (campaign.getBudget() == null) {
            return true; // No budget limit
        }

        BigDecimal consumed = campaign.getBudgetConsumed() != null ? campaign.getBudgetConsumed() : BigDecimal.ZERO;
        BigDecimal newConsumed = consumed.add(amount);

        if (newConsumed.compareTo(campaign.getBudget()) > 0) {
            logger.warn("Budget exceeded for campaign {}: requested {}, available {}", 
                campaignId, amount, campaign.getBudget().subtract(consumed));
            return false;
        }

        campaign.setBudgetConsumed(newConsumed);
        campaignRepository.save(campaign);
        
        logger.info("Reserved budget {} for campaign {}, new consumed: {}", amount, campaignId, newConsumed);
        return true;
    }

    @Transactional
    public void releaseBudget(String campaignId, BigDecimal amount) {
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));

        BigDecimal consumed = campaign.getBudgetConsumed() != null ? campaign.getBudgetConsumed() : BigDecimal.ZERO;
        BigDecimal newConsumed = consumed.subtract(amount);
        
        if (newConsumed.compareTo(BigDecimal.ZERO) < 0) {
            newConsumed = BigDecimal.ZERO;
        }

        campaign.setBudgetConsumed(newConsumed);
        campaignRepository.save(campaign);
        
        logger.info("Released budget {} for campaign {}, new consumed: {}", amount, campaignId, newConsumed);
    }

    @Transactional
    public void incrementRedemptionCount(String campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));

        Integer current = campaign.getCurrentRedemptions() != null ? campaign.getCurrentRedemptions() : 0;
        campaign.setCurrentRedemptions(current + 1);
        campaignRepository.save(campaign);
        
        logger.debug("Incremented redemption count for campaign {}, new count: {}", campaignId, current + 1);
    }

    @Transactional
    public void decrementRedemptionCount(String campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));

        Integer current = campaign.getCurrentRedemptions() != null ? campaign.getCurrentRedemptions() : 0;
        if (current > 0) {
            campaign.setCurrentRedemptions(current - 1);
            campaignRepository.save(campaign);
            logger.debug("Decremented redemption count for campaign {}, new count: {}", campaignId, current - 1);
        }
    }

    public boolean hasReachedRedemptionLimit(String campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
            .orElseThrow(() -> new RuntimeException("Campaign not found: " + campaignId));

        if (campaign.getMaxRedemptions() == null) {
            return false; // No limit
        }

        Integer current = campaign.getCurrentRedemptions() != null ? campaign.getCurrentRedemptions() : 0;
        return current >= campaign.getMaxRedemptions();
    }
}
