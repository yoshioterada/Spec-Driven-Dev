package com.skishop.platform.point.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public class RedemptionRequest {
    
    @NotNull(message = "Points are required")
    @Min(value = 1, message = "Points must be at least 1")
    private Long points;
    
    @NotNull(message = "Cart ID is required")
    private String cartId;
    
    private Integer ttlSeconds = 1800; // Default 30 minutes

    public RedemptionRequest() {
    }

    public RedemptionRequest(Long points, String cartId, Integer ttlSeconds) {
        this.points = points;
        this.cartId = cartId;
        this.ttlSeconds = ttlSeconds;
    }

    public Long getPoints() {
        return points;
    }

    public void setPoints(Long points) {
        this.points = points;
    }

    public String getCartId() {
        return cartId;
    }

    public void setCartId(String cartId) {
        this.cartId = cartId;
    }

    public Integer getTtlSeconds() {
        return ttlSeconds;
    }

    public void setTtlSeconds(Integer ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
    }
}
