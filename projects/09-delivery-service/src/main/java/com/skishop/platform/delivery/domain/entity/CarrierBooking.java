package com.skishop.platform.delivery.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Carrier booking entity representing the carrier label and tracking information.
 */
@Entity
@Table(name = "carrier_booking")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CarrierBooking {

    @Id
    @Column(name = "id", length = 26, nullable = false)
    private String id; // ULID

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipment_id", nullable = false)
    @JsonIgnore
    private Shipment shipment;

    @Column(name = "carrier_code", nullable = false, length = 50)
    private String carrierCode;

    @Column(name = "tracking_number", length = 100, unique = true)
    private String trackingNumber;

    @Column(name = "cost", precision = 10, scale = 2)
    private BigDecimal cost;

    @Column(name = "label_issued_at")
    private Instant labelIssuedAt;

    @Column(name = "handoff_at")
    private Instant handoffAt;
}
