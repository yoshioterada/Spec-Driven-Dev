package com.skishop.platform.coupon.jobs;

import com.skishop.platform.coupon.domain.Campaign;
import com.skishop.platform.coupon.domain.CampaignStatus;
import com.skishop.platform.coupon.repository.CampaignRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Component
public class CampaignActivationJob {

    private static final Logger logger = LoggerFactory.getLogger(CampaignActivationJob.class);

    private final CampaignRepository campaignRepository;

    public CampaignActivationJob(CampaignRepository campaignRepository) {
        this.campaignRepository = campaignRepository;
    }

    @Scheduled(cron = "0 */5 * * * *") // Every 5 minutes
    @Transactional
    public void activateCampaigns() {
        logger.debug("Running campaign activation job");
        
        OffsetDateTime now = OffsetDateTime.now();
        
        // Find campaigns that should be activated
        List<Campaign> campaigns = campaignRepository.findAll().stream()
            .filter(c -> c.getStatus() == CampaignStatus.DRAFT)
            .filter(c -> c.getStartAt().isBefore(now) || c.getStartAt().isEqual(now))
            .filter(c -> c.getEndAt().isAfter(now))
            .toList();
        
        for (Campaign campaign : campaigns) {
            campaign.setStatus(CampaignStatus.ACTIVE);
            campaignRepository.save(campaign);
            logger.info("Activated campaign: {}", campaign.getId());
        }
        
        if (!campaigns.isEmpty()) {
            logger.info("Activated {} campaigns", campaigns.size());
        }
    }

    @Scheduled(cron = "0 */5 * * * *") // Every 5 minutes
    @Transactional
    public void deactivateCampaigns() {
        logger.debug("Running campaign deactivation job");
        
        OffsetDateTime now = OffsetDateTime.now();
        
        // Find campaigns that should be deactivated (expired)
        List<Campaign> campaigns = campaignRepository.findAll().stream()
            .filter(c -> c.getStatus() == CampaignStatus.ACTIVE)
            .filter(c -> c.getEndAt().isBefore(now) || c.getEndAt().isEqual(now))
            .toList();
        
        for (Campaign campaign : campaigns) {
            campaign.setStatus(CampaignStatus.EXPIRED);
            campaignRepository.save(campaign);
            logger.info("Expired campaign: {}", campaign.getId());
        }
        
        if (!campaigns.isEmpty()) {
            logger.info("Expired {} campaigns", campaigns.size());
        }
    }
}
