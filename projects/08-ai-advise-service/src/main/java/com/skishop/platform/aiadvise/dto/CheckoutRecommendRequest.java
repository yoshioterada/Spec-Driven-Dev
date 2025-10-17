package com.skishop.platform.aiadvise.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Request DTO for checkout recommendations.
 */
public record CheckoutRecommendRequest(
    @NotNull
    String cartId,
    
    @NotEmpty
    List<String> skuIds,
    
    String channel,
    
    String locale,
    
    Map<String, Boolean> featureFlags,
    
    String customerHash
) {
}
