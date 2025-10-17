package com.skishop.platform.point.dto;

import java.time.OffsetDateTime;

public class RedemptionTokenDto {
    private String reservationId;
    private String customerId;
    private Long points;
    private OffsetDateTime expiresAt;

    public RedemptionTokenDto() {
    }

    public RedemptionTokenDto(String reservationId, String customerId, Long points, OffsetDateTime expiresAt) {
        this.reservationId = reservationId;
        this.customerId = customerId;
        this.points = points;
        this.expiresAt = expiresAt;
    }

    public String getReservationId() {
        return reservationId;
    }

    public void setReservationId(String reservationId) {
        this.reservationId = reservationId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public Long getPoints() {
        return points;
    }

    public void setPoints(Long points) {
        this.points = points;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }
}
