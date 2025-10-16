package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "order_shipment")
@EntityListeners(AuditingEntityListener.class)
public class OrderShipment {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @Column(name = "order_id", nullable = false, length = 26)
    private String orderId;
    
    @Column(name = "shipment_id", nullable = false, unique = true, length = 26)
    private String shipmentId;
    
    @Column(name = "warehouse_id", length = 26)
    private String warehouseId;
    
    @Column(length = 100)
    private String carrier;
    
    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ShipmentStatus status;
    
    @Column(name = "shipped_at")
    private ZonedDateTime shippedAt;
    
    @Column(name = "delivered_at")
    private ZonedDateTime deliveredAt;
    
    @CreatedDate
    @Column(name = "created_at", nullable = false)
    private ZonedDateTime createdAt;
    
    @OneToMany(mappedBy = "shipment", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ShipmentPackage> packages = new ArrayList<>();
    
    protected OrderShipment() {
        // JPA
    }
    
    public OrderShipment(String orderId, String shipmentId, String warehouseId) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.orderId = Objects.requireNonNull(orderId, "Order ID cannot be null");
        this.shipmentId = Objects.requireNonNull(shipmentId, "Shipment ID cannot be null");
        this.warehouseId = warehouseId;
        this.status = ShipmentStatus.PENDING;
    }
    
    public void updateStatus(ShipmentStatus newStatus) {
        this.status = newStatus;
    }
    
    public void markShipped(String carrier, String trackingNumber, ZonedDateTime timestamp) {
        this.status = ShipmentStatus.SHIPPED;
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
        this.shippedAt = timestamp;
    }
    
    public void markDelivered(ZonedDateTime timestamp) {
        this.status = ShipmentStatus.DELIVERED;
        this.deliveredAt = timestamp;
    }
    
    public void addPackage(ShipmentPackage pkg) {
        packages.add(pkg);
        pkg.setShipment(this);
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public String getOrderId() {
        return orderId;
    }
    
    public String getShipmentId() {
        return shipmentId;
    }
    
    public String getWarehouseId() {
        return warehouseId;
    }
    
    public String getCarrier() {
        return carrier;
    }
    
    public String getTrackingNumber() {
        return trackingNumber;
    }
    
    public ShipmentStatus getStatus() {
        return status;
    }
    
    public ZonedDateTime getShippedAt() {
        return shippedAt;
    }
    
    public ZonedDateTime getDeliveredAt() {
        return deliveredAt;
    }
    
    public ZonedDateTime getCreatedAt() {
        return createdAt;
    }
    
    public List<ShipmentPackage> getPackages() {
        return new ArrayList<>(packages);
    }
}
