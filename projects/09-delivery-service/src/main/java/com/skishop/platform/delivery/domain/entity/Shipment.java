package com.skishop.platform.delivery.domain.entity;

import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Shipment aggregate root entity.
 * Represents a shipment for delivery, including its status, channel, and associated items.
 */
@Entity
@Table(name = "shipment")
@EntityListeners(AuditingEntityListener.class)
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Shipment {

    @Id
    @Column(name = "id", length = 26, nullable = false)
    private String id; // ULID

    @Column(name = "order_id", length = 26, nullable = false)
    private String orderId; // ULID

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 50)
    private ShipmentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "fulfillment_channel", nullable = false, length = 50)
    private FulfillmentChannel fulfillmentChannel;

    @Column(name = "promised_delivery")
    private Instant promisedDelivery;

    @Column(name = "fraud_hold")
    @Builder.Default
    private boolean fraudHold = false;

    @Version
    @Column(name = "version")
    private Integer version;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "shipment", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<PackageItem> packages = new ArrayList<>();

    @OneToOne(mappedBy = "shipment", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private CarrierBooking booking;

    @OneToOne(mappedBy = "shipment", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private PickupWindow pickup;

    /**
     * Advance the shipment to a new status.
     * 
     * @param targetStatus the target status
     * @param occurredAt timestamp of the status change
     */
    public void advanceStatus(ShipmentStatus targetStatus, Instant occurredAt) {
        this.status = targetStatus;
        this.updatedAt = occurredAt;
    }

    /**
     * Apply a fraud hold to the shipment.
     */
    public void applyFraudHold() {
        this.fraudHold = true;
        this.status = ShipmentStatus.ON_HOLD;
    }

    /**
     * Release a fraud hold from the shipment.
     */
    public void releaseFraudHold() {
        this.fraudHold = false;
        if (this.status == ShipmentStatus.ON_HOLD) {
            this.status = ShipmentStatus.READY_FOR_LABEL;
        }
    }

    /**
     * Add a package item to the shipment.
     * 
     * @param packageItem the package item to add
     */
    public void addPackage(PackageItem packageItem) {
        packages.add(packageItem);
        packageItem.setShipment(this);
    }

    /**
     * Assign carrier booking to the shipment.
     * 
     * @param carrierBooking the carrier booking
     */
    public void assignBooking(CarrierBooking carrierBooking) {
        this.booking = carrierBooking;
        carrierBooking.setShipment(this);
    }

    /**
     * Assign pickup window to the shipment.
     * 
     * @param pickupWindow the pickup window
     */
    public void assignPickup(PickupWindow pickupWindow) {
        this.pickup = pickupWindow;
        pickupWindow.setShipment(this);
    }
}
