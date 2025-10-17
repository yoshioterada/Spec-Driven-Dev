package com.skishop.platform.coupon.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.coupon.domain.Coupon;
import com.skishop.platform.coupon.domain.CouponStatus;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEvent;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEventRepository;
import com.skishop.platform.coupon.observability.MetricsService;
import com.skishop.platform.coupon.repository.CouponRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Component
public class CouponExpirationJob {

    private static final Logger logger = LoggerFactory.getLogger(CouponExpirationJob.class);

    private final CouponRepository couponRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final MetricsService metricsService;

    public CouponExpirationJob(CouponRepository couponRepository,
                              OutboxEventRepository outboxEventRepository,
                              ObjectMapper objectMapper,
                              MetricsService metricsService) {
        this.couponRepository = couponRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.metricsService = metricsService;
    }

    @Scheduled(cron = "0 0 * * * *") // Every hour
    @Transactional
    public void expireCoupons() {
        logger.debug("Running coupon expiration job");
        
        OffsetDateTime now = OffsetDateTime.now();
        
        // Find active coupons that have expired
        List<Coupon> expiredCoupons = couponRepository.findAll().stream()
            .filter(c -> c.getStatus() == CouponStatus.ACTIVE)
            .filter(c -> c.getExpiresAt().isBefore(now))
            .toList();
        
        for (Coupon coupon : expiredCoupons) {
            coupon.setStatus(CouponStatus.EXPIRED);
            couponRepository.save(coupon);
            
            // Publish expiration event
            publishCouponExpiredEvent(coupon);
            
            logger.info("Expired coupon: {}", coupon.getId());
        }
        
        if (!expiredCoupons.isEmpty()) {
            metricsService.recordCouponExpired(expiredCoupons.size());
            logger.info("Expired {} coupons", expiredCoupons.size());
        }
    }

    private void publishCouponExpiredEvent(Coupon coupon) {
        try {
            Map<String, Object> payload = Map.of(
                "couponId", coupon.getId(),
                "campaignId", coupon.getCampaignId(),
                "expiredAt", coupon.getExpiresAt().toString(),
                "budgetRestored", "0"
            );

            OutboxEvent event = new OutboxEvent();
            event.setEventType("Campaign.Coupon.Expired");
            event.setAggregateId(coupon.getId());
            event.setPayload(objectMapper.writeValueAsString(payload));

            outboxEventRepository.save(event);
        } catch (Exception e) {
            logger.error("Failed to publish coupon expired event for coupon: {}", coupon.getId(), e);
        }
    }
}
