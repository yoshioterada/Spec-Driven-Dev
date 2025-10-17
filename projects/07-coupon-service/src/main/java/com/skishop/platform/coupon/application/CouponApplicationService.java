package com.skishop.platform.coupon.application;

import com.skishop.platform.coupon.domain.*;
import com.skishop.platform.coupon.dto.*;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEvent;
import com.skishop.platform.coupon.infrastructure.outbox.OutboxEventRepository;
import com.skishop.platform.coupon.observability.MetricsService;
import com.skishop.platform.coupon.observability.RateLimitService;
import com.skishop.platform.coupon.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.codec.digest.DigestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@Service
public class CouponApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(CouponApplicationService.class);
    private static final String COUPON_CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int COUPON_CODE_LENGTH = 12;
    
    private final CouponRepository couponRepository;
    private final CouponCustomerRepository couponCustomerRepository;
    private final CouponRedemptionRepository couponRedemptionRepository;
    private final CampaignRepository campaignRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final MetricsService metricsService;
    private final RateLimitService rateLimitService;
    private final Random random;

    public CouponApplicationService(
            CouponRepository couponRepository,
            CouponCustomerRepository couponCustomerRepository,
            CouponRedemptionRepository couponRedemptionRepository,
            CampaignRepository campaignRepository,
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            MetricsService metricsService,
            RateLimitService rateLimitService) {
        this.couponRepository = couponRepository;
        this.couponCustomerRepository = couponCustomerRepository;
        this.couponRedemptionRepository = couponRedemptionRepository;
        this.campaignRepository = campaignRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.metricsService = metricsService;
        this.rateLimitService = rateLimitService;
        this.random = new Random();
    }

    @Transactional
    public CouponDto issueCoupon(IssueCouponRequest request) {
        long startTime = System.nanoTime();
        
        try {
            logger.info("Issuing coupon for campaign: {}", request.campaignId());
            
            // Validate campaign exists and is active
            Campaign campaign = campaignRepository.findById(request.campaignId())
                .orElseThrow(() -> new RuntimeException("Campaign not found: " + request.campaignId()));
            
            if (campaign.getStatus() != CampaignStatus.ACTIVE) {
                throw new RuntimeException("Campaign is not active: " + campaign.getStatus());
            }
            
            // Generate unique coupon code
            String code = generateCouponCode();
            String codeHash = DigestUtils.sha256Hex(code);
            
            // Create coupon
            Coupon coupon = new Coupon();
            coupon.setCampaignId(request.campaignId());
            coupon.setCode(code);
            coupon.setCodeHash(codeHash);
            coupon.setType(request.type());
            coupon.setDiscountType(request.discountType());
            coupon.setDiscountValue(request.discountValue());
            coupon.setMinPurchaseAmount(request.minPurchaseAmount());
            coupon.setMaxDiscountAmount(request.maxDiscountAmount());
            coupon.setIssuedAt(OffsetDateTime.now());
            coupon.setExpiresAt(request.expiresAt());
            coupon.setMetadata(request.metadata());
            
            Coupon saved = couponRepository.save(coupon);
            
            // Assign to customer if provided
            if (request.customerId() != null && !request.customerId().isBlank()) {
                assignCouponToCustomer(saved.getId(), request.customerId());
            }
            
            // Publish event
            publishCouponIssuedEvent(saved, request.customerId());
            
            metricsService.recordCouponIssued();
            logger.info("Coupon issued with ID: {}", saved.getId());
            
            return mapToDto(saved);
        } finally {
            long duration = System.nanoTime() - startTime;
            metricsService.recordIssuanceLatency(duration, TimeUnit.NANOSECONDS);
        }
    }

    @Transactional
    public void assignCoupon(String couponId, AssignCouponRequest request) {
        logger.info("Assigning coupon {} to customer {}", couponId, request.customerId());
        
        Coupon coupon = couponRepository.findById(couponId)
            .orElseThrow(() -> new RuntimeException("Coupon not found: " + couponId));
        
        if (coupon.getStatus() != CouponStatus.ACTIVE) {
            throw new RuntimeException("Coupon is not active: " + coupon.getStatus());
        }
        
        assignCouponToCustomer(couponId, request.customerId());
        
        logger.info("Coupon assigned successfully");
    }

    @Transactional(readOnly = true)
    public ValidationResultDto validateCoupon(ValidateCouponRequest request) {
        long startTime = System.nanoTime();
        
        try {
            logger.debug("Validating coupon: {}", request.couponCode());
            
            // Check rate limit
            if (!rateLimitService.checkCustomerRateLimit(request.customerId(), 100, Duration.ofMinutes(1))) {
                metricsService.recordValidationFailure("rate_limit_exceeded");
                return new ValidationResultDto(false, null, BigDecimal.ZERO, "Rate limit exceeded");
            }
            
            String codeHash = DigestUtils.sha256Hex(request.couponCode());
            
            Coupon coupon = couponRepository.findByCodeHash(codeHash).orElse(null);
            
            if (coupon == null) {
                metricsService.recordValidationFailure("coupon_not_found");
                return new ValidationResultDto(false, null, BigDecimal.ZERO, "Coupon not found");
            }
            
            if (coupon.getStatus() != CouponStatus.ACTIVE) {
                metricsService.recordValidationFailure("coupon_not_active");
                return new ValidationResultDto(false, coupon.getId(), BigDecimal.ZERO, 
                    "Coupon is not active: " + coupon.getStatus());
            }
            
            if (coupon.getExpiresAt().isBefore(OffsetDateTime.now())) {
                metricsService.recordValidationFailure("coupon_expired");
                return new ValidationResultDto(false, coupon.getId(), BigDecimal.ZERO, "Coupon has expired");
            }
            
            // Check minimum purchase amount
            if (coupon.getMinPurchaseAmount() != null && 
                request.cartTotal().compareTo(coupon.getMinPurchaseAmount()) < 0) {
                metricsService.recordValidationFailure("min_purchase_not_met");
                return new ValidationResultDto(false, coupon.getId(), BigDecimal.ZERO, 
                    "Minimum purchase amount not met: " + coupon.getMinPurchaseAmount());
            }
            
            // Calculate discount
            BigDecimal discountAmount = calculateDiscount(coupon, request.cartTotal());
            
            metricsService.recordValidationSuccess();
            return new ValidationResultDto(true, coupon.getId(), discountAmount, "Coupon is valid");
        } finally {
            long duration = System.nanoTime() - startTime;
            metricsService.recordValidationLatency(duration, TimeUnit.NANOSECONDS);
        }
    }

    @Transactional(readOnly = true)
    public CouponDto getCoupon(String id) {
        logger.debug("Getting coupon: {}", id);
        
        Coupon coupon = couponRepository.findById(id)
            .orElseThrow(() -> new RuntimeException("Coupon not found: " + id));
        
        return mapToDto(coupon);
    }

    private void assignCouponToCustomer(String couponId, String customerId) {
        CouponCustomer assignment = new CouponCustomer();
        assignment.setCouponId(couponId);
        assignment.setCustomerId(customerId);
        couponCustomerRepository.save(assignment);
    }

    private BigDecimal calculateDiscount(Coupon coupon, BigDecimal cartTotal) {
        BigDecimal discount = BigDecimal.ZERO;
        
        if (coupon.getDiscountType() == DiscountType.PERCENTAGE) {
            discount = cartTotal.multiply(coupon.getDiscountValue()).divide(new BigDecimal("100"));
        } else if (coupon.getDiscountType() == DiscountType.FIXED_AMOUNT) {
            discount = coupon.getDiscountValue();
        }
        
        // Apply max discount cap if specified
        if (coupon.getMaxDiscountAmount() != null && 
            discount.compareTo(coupon.getMaxDiscountAmount()) > 0) {
            discount = coupon.getMaxDiscountAmount();
        }
        
        return discount;
    }

    private String generateCouponCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < COUPON_CODE_LENGTH; i++) {
            code.append(COUPON_CODE_CHARS.charAt(random.nextInt(COUPON_CODE_CHARS.length())));
        }
        return code.toString();
    }

    private void publishCouponIssuedEvent(Coupon coupon, String customerId) {
        try {
            Map<String, Object> payload = Map.of(
                "couponId", coupon.getId(),
                "campaignId", coupon.getCampaignId(),
                "customerId", customerId != null ? customerId : "",
                "expiresAt", coupon.getExpiresAt().toString(),
                "metadata", coupon.getMetadata() != null ? coupon.getMetadata() : ""
            );
            
            OutboxEvent event = new OutboxEvent();
            event.setEventType("Campaign.Coupon.Issued");
            event.setAggregateId(coupon.getId());
            event.setPayload(objectMapper.writeValueAsString(payload));
            
            outboxEventRepository.save(event);
            
            logger.debug("Coupon issued event published for coupon: {}", coupon.getId());
        } catch (Exception e) {
            logger.error("Failed to publish coupon issued event", e);
            throw new RuntimeException("Failed to publish event", e);
        }
    }

    private CouponDto mapToDto(Coupon coupon) {
        return new CouponDto(
            coupon.getId(),
            coupon.getCampaignId(),
            coupon.getCode(),
            coupon.getType(),
            coupon.getStatus(),
            coupon.getDiscountType(),
            coupon.getDiscountValue(),
            coupon.getMinPurchaseAmount(),
            coupon.getMaxDiscountAmount(),
            coupon.getIssuedAt(),
            coupon.getExpiresAt(),
            coupon.getMetadata(),
            coupon.getCreatedAt()
        );
    }

    @Transactional(readOnly = true)
    public Page<RedemptionDto> getRedemptionHistory(String couponId, Pageable pageable) {
        logger.debug("Getting redemption history for coupon: {}", couponId);
        
        return couponRedemptionRepository.findByCouponIdOrderByRedeemedAtDesc(couponId, pageable)
            .map(redemption -> new RedemptionDto(
                redemption.getId(),
                redemption.getCouponId(),
                redemption.getOrderId(),
                redemption.getCustomerId(),
                redemption.getDiscountValue(),
                redemption.getStatus(),
                redemption.getRedeemedAt()
            ));
    }
}
