package com.skishop.platform.delivery.domain.entity;

import com.skishop.platform.delivery.domain.enums.PickupStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Pickup entity representing a pickup reservation and its lifecycle.
 */
@Entity
@Table(name = "pickup")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Pickup {

    @Id
    @Column(length = 26)
    private String id;

    @Column(name = "shipment_id", nullable = false, length = 26)
    private String shipmentId;

    @Column(name = "location_id", nullable = false, length = 50)
    private String locationId;

    @Column(name = "location_type", length = 20)
    private String locationType; // STORE, LOCKER

    @Column(name = "pickup_time", nullable = false)
    private Instant pickupTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PickupStatus status;

    @Column(name = "qr_code", unique = true, length = 100)
    private String qrCode;

    @Column(name = "customer_phone", length = 20)
    private String customerPhone;

    @Column(name = "special_instructions", columnDefinition = "TEXT")
    private String specialInstructions;

    @Column(name = "reserved_at", nullable = false)
    private Instant reservedAt;

    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Version
    private Long version;

    /**
     * Check in to the pickup.
     */
    public void checkIn(Instant timestamp) {
        if (status != PickupStatus.RESERVED) {
            throw new IllegalStateException("Can only check in to reserved pickups");
        }
        this.status = PickupStatus.CHECKED_IN;
        this.checkedInAt = timestamp;
    }

    /**
     * Complete the pickup.
     */
    public void complete(Instant timestamp) {
        if (status != PickupStatus.CHECKED_IN) {
            throw new IllegalStateException("Can only complete checked-in pickups");
        }
        this.status = PickupStatus.COMPLETED;
        this.completedAt = timestamp;
    }

    /**
     * Cancel the pickup.
     */
    public void cancel(Instant timestamp) {
        if (status == PickupStatus.COMPLETED) {
            throw new IllegalStateException("Cannot cancel completed pickups");
        }
        this.status = PickupStatus.CANCELLED;
        this.cancelledAt = timestamp;
    }
}
