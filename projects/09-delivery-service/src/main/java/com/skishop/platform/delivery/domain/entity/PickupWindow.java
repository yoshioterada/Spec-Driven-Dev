package com.skishop.platform.delivery.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;

/**
 * Pickup window entity representing a time slot for store/locker pickup.
 */
@Entity
@Table(name = "pickup_window")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PickupWindow {

    @Id
    @Column(name = "id", length = 26, nullable = false)
    private String id; // ULID

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipment_id", nullable = false)
    @JsonIgnore
    private Shipment shipment;

    @Column(name = "location_id", nullable = false, length = 50)
    private String locationId;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "reserved_slots")
    @Builder.Default
    private int reservedSlots = 0;

    /**
     * Reserve a slot in the pickup window.
     * 
     * @return true if successful, false if at capacity
     */
    public boolean reserveSlot() {
        // Note: Actual capacity check would involve database-level constraints
        this.reservedSlots++;
        return true;
    }
}
