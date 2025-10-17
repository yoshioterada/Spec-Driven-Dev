package com.skishop.platform.point.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public class AccrualRequest {
    
    @NotNull(message = "Points are required")
    @Min(value = 1, message = "Points must be at least 1")
    private Long points;
    
    @NotNull(message = "Reason is required")
    private String reason;
    
    private String referenceId;

    public AccrualRequest() {
    }

    public AccrualRequest(Long points, String reason, String referenceId) {
        this.points = points;
        this.reason = reason;
        this.referenceId = referenceId;
    }

    public Long getPoints() {
        return points;
    }

    public void setPoints(Long points) {
        this.points = points;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public void setReferenceId(String referenceId) {
        this.referenceId = referenceId;
    }
}
