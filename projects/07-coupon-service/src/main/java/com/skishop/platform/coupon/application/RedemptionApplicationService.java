package com.skishop.platform.coupon.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.coupon.domain.*;
import com.skishop.platform.coupon.dto.RedeemCouponRequest;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEvent;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEventRepository;
import com.skishop.platform.coupon.observability.MetricsService;
import com.skishop.platform.coupon.repository.*;
import org.apache.commons.codec.digest.DigestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class RedemptionApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(RedemptionApplicationService.class);

    private final CouponRepository couponRepository;
    private final CouponRedemptionRepository couponRedemptionRepository;
    private final CampaignRepository campaignRepository;
    private final BudgetDomainService budgetDomainService;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final MetricsService metricsService;

    public RedemptionApplicationService(
            CouponRepository couponRepository,
            CouponRedemptionRepository couponRedemptionRepository,
            CampaignRepository campaignRepository,
            BudgetDomainService budgetDomainService,
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            MetricsService metricsService) {
        this.couponRepository = couponRepository;
        this.couponRedemptionRepository = couponRedemptionRepository;
        this.campaignRepository = campaignRepository;
        this.budgetDomainService = budgetDomainService;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.metricsService = metricsService;
    }

    @Transactional
    public void redeemCoupon(RedeemCouponRequest request) {
        long startTime = System.nanoTime();
        
        try {
            logger.info("Redeeming coupon: {} for order: {}", request.couponCode(), request.orderId());

            String codeHash = DigestUtils.sha256Hex(request.couponCode());
            Coupon coupon = couponRepository.findByCodeHash(codeHash)
                .orElseThrow(() -> new RuntimeException("Coupon not found: " + request.couponCode()));

            // Validate coupon status
            if (coupon.getStatus() != CouponStatus.ACTIVE) {
                throw new RuntimeException("Coupon is not active: " + coupon.getStatus());
            }

            // Check expiration
            if (coupon.getExpiresAt().isBefore(OffsetDateTime.now())) {
                throw new RuntimeException("Coupon has expired");
            }

            // Reserve budget
            if (!budgetDomainService.reserveBudget(coupon.getCampaignId(), request.discountValue())) {
                metricsService.recordBudgetExceeded(coupon.getCampaignId());
                throw new RuntimeException("Campaign budget exceeded");
            }

            // Check redemption limit
            if (budgetDomainService.hasReachedRedemptionLimit(coupon.getCampaignId())) {
                budgetDomainService.releaseBudget(coupon.getCampaignId(), request.discountValue());
                throw new RuntimeException("Campaign redemption limit reached");
            }

            // Update coupon status
            coupon.setStatus(CouponStatus.REDEEMED);
            couponRepository.save(coupon);

            // Create redemption record
            CouponRedemption redemption = new CouponRedemption();
            redemption.setCouponId(coupon.getId());
            redemption.setOrderId(request.orderId());
            redemption.setCustomerId(request.customerId());
            redemption.setDiscountValue(request.discountValue());
            redemption.setRedeemedAt(OffsetDateTime.now());
            redemption.setStatus(RedemptionStatus.CONFIRMED);
            couponRedemptionRepository.save(redemption);

            // Increment redemption count
            budgetDomainService.incrementRedemptionCount(coupon.getCampaignId());

            // Publish event
            publishCouponRedeemedEvent(coupon, redemption);

            metricsService.recordCouponRedeemed();
            logger.info("Coupon redeemed successfully: {}", coupon.getId());
        } finally {
            long duration = System.nanoTime() - startTime;
            metricsService.recordRedemptionLatency(duration, TimeUnit.NANOSECONDS);
        }
    }

    @Transactional
    public void reverseRedemption(String orderId) {
        logger.info("Reversing redemption for order: {}", orderId);

        CouponRedemption redemption = couponRedemptionRepository.findByOrderId(orderId)
            .orElseThrow(() -> new RuntimeException("Redemption not found for order: " + orderId));

        Coupon coupon = couponRepository.findById(redemption.getCouponId())
            .orElseThrow(() -> new RuntimeException("Coupon not found: " + redemption.getCouponId()));

        // Update redemption status
        redemption.setStatus(RedemptionStatus.REVERSED);
        couponRedemptionRepository.save(redemption);

        // Restore coupon status
        coupon.setStatus(CouponStatus.ACTIVE);
        couponRepository.save(coupon);

        // Release budget
        budgetDomainService.releaseBudget(coupon.getCampaignId(), redemption.getDiscountValue());

        // Decrement redemption count
        budgetDomainService.decrementRedemptionCount(coupon.getCampaignId());

        // Publish event
        publishCouponRevokedEvent(coupon, orderId, "Order canceled");

        logger.info("Redemption reversed for coupon: {}", coupon.getId());
    }

    @Transactional
    public void revokeCoupon(String couponId, String reason) {
        logger.info("Revoking coupon: {} for reason: {}", couponId, reason);

        Coupon coupon = couponRepository.findById(couponId)
            .orElseThrow(() -> new RuntimeException("Coupon not found: " + couponId));

        // Update coupon status
        coupon.setStatus(CouponStatus.REVOKED);
        couponRepository.save(coupon);

        // Publish event
        publishCouponRevokedEvent(coupon, null, reason);

        metricsService.recordCouponRevoked();
        logger.info("Coupon revoked: {}", couponId);
    }

    private void publishCouponRedeemedEvent(Coupon coupon, CouponRedemption redemption) {
        try {
            Map<String, Object> payload = Map.of(
                "couponId", coupon.getId(),
                "orderId", redemption.getOrderId(),
                "customerId", redemption.getCustomerId(),
                "discountValue", redemption.getDiscountValue().toString(),
                "balanceRemaining", "0" // Simplified - single use coupons
            );

            OutboxEvent event = new OutboxEvent();
            event.setEventType("Campaign.Coupon.Redeemed");
            event.setAggregateId(coupon.getId());
            event.setPayload(objectMapper.writeValueAsString(payload));

            outboxEventRepository.save(event);

            logger.debug("Coupon redeemed event published for coupon: {}", coupon.getId());
        } catch (Exception e) {
            logger.error("Failed to publish coupon redeemed event", e);
            throw new RuntimeException("Failed to publish event", e);
        }
    }

    private void publishCouponRevokedEvent(Coupon coupon, String orderId, String reason) {
        try {
            Map<String, Object> payload = Map.of(
                "couponId", coupon.getId(),
                "reason", reason,
                "customerId", "",
                "orderId", orderId != null ? orderId : ""
            );

            OutboxEvent event = new OutboxEvent();
            event.setEventType("Campaign.Coupon.Revoked");
            event.setAggregateId(coupon.getId());
            event.setPayload(objectMapper.writeValueAsString(payload));

            outboxEventRepository.save(event);

            logger.debug("Coupon revoked event published for coupon: {}", coupon.getId());
        } catch (Exception e) {
            logger.error("Failed to publish coupon revoked event", e);
            throw new RuntimeException("Failed to publish event", e);
        }
    }
}
