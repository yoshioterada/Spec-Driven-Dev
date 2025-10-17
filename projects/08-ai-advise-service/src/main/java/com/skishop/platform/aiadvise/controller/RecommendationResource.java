package com.skishop.platform.aiadvise.controller;

import com.skishop.platform.aiadvise.dto.CheckoutRecommendRequest;
import com.skishop.platform.aiadvise.dto.RecommendationResponse;
import com.skishop.platform.aiadvise.service.RecommendationApplicationService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * REST controller for recommendation APIs.
 */
@RestController
@RequestMapping("/api/v1/recommendations")
public class RecommendationResource {

    private static final Logger logger = LoggerFactory.getLogger(RecommendationResource.class);
    private static final Duration IDEMPOTENCY_TTL = Duration.ofMinutes(30);

    private final RecommendationApplicationService recommendationService;
    private final RedisTemplate<String, Object> redisTemplate;

    public RecommendationResource(
            RecommendationApplicationService recommendationService,
            RedisTemplate<String, Object> redisTemplate) {
        this.recommendationService = recommendationService;
        this.redisTemplate = redisTemplate;
    }

    /**
     * Generate checkout-time recommendations.
     * Implements idempotency to prevent duplicate recommendation generation.
     */
    @PostMapping("/checkout")
    public ResponseEntity<RecommendationResponse> checkoutRecommendations(
            @Valid @RequestBody CheckoutRecommendRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        logger.info("Checkout recommendation request for cart: {}", request.cartId());

        // Check idempotency if key provided
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            String cacheKey = "idempotency:recommendation:checkout:" + idempotencyKey;
            
            // Check if we've already processed this request
            Object cachedResponse = redisTemplate.opsForValue().get(cacheKey);
            if (cachedResponse instanceof RecommendationResponse response) {
                logger.debug("Returning cached response for idempotency key: {}", idempotencyKey);
                return ResponseEntity.ok(response);
            }

            // Generate new recommendation
            RecommendationResponse response = recommendationService.generateCheckoutAdvice(request);

            // Cache for idempotency
            redisTemplate.opsForValue().set(
                cacheKey, 
                response, 
                IDEMPOTENCY_TTL.toMillis(), 
                TimeUnit.MILLISECONDS
            );

            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        }

        // No idempotency key - just generate recommendation
        RecommendationResponse response = recommendationService.generateCheckoutAdvice(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Exception handler for recommendation errors.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleException(Exception e) {
        logger.error("Error processing recommendation request", e);
        
        ErrorResponse error = new ErrorResponse(
            "RECOMMENDATION_ERROR",
            "Failed to generate recommendations",
            e.getMessage()
        );
        
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }

    /**
     * Error response DTO following RFC7807.
     */
    record ErrorResponse(
        String type,
        String title,
        String detail
    ) {}
}
