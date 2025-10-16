package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.ZonedDateTime;
import java.util.Objects;

@Entity
@Table(name = "procurement_task")
@EntityListeners(AuditingEntityListener.class)
public class ProcurementTask {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @Column(name = "order_id", nullable = false, length = 26)
    private String orderId;
    
    @Column(name = "order_line_id", nullable = false, length = 26)
    private String orderLineId;
    
    @Column(nullable = false, length = 100)
    private String sku;
    
    @Column(name = "quantity_needed", nullable = false)
    private Integer quantityNeeded;
    
    @Column(name = "vendor_id", length = 26)
    private String vendorId;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ProcurementStatus status;
    
    @Column(name = "expected_ship_date")
    private ZonedDateTime expectedShipDate;
    
    @CreatedDate
    @Column(name = "created_at", nullable = false)
    private ZonedDateTime createdAt;
    
    @Column(name = "completed_at")
    private ZonedDateTime completedAt;
    
    protected ProcurementTask() {
        // JPA
    }
    
    public ProcurementTask(String orderId, String orderLineId, String sku, Integer quantityNeeded) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.orderId = Objects.requireNonNull(orderId, "Order ID cannot be null");
        this.orderLineId = Objects.requireNonNull(orderLineId, "Order line ID cannot be null");
        this.sku = Objects.requireNonNull(sku, "SKU cannot be null");
        this.quantityNeeded = Objects.requireNonNull(quantityNeeded, "Quantity needed cannot be null");
        this.status = ProcurementStatus.PENDING;
    }
    
    public void updateStatus(ProcurementStatus newStatus) {
        this.status = newStatus;
        if (newStatus == ProcurementStatus.COMPLETED || newStatus == ProcurementStatus.FAILED || newStatus == ProcurementStatus.CANCELED) {
            this.completedAt = ZonedDateTime.now();
        }
    }
    
    public void setVendorId(String vendorId) {
        this.vendorId = vendorId;
    }
    
    public void setExpectedShipDate(ZonedDateTime expectedShipDate) {
        this.expectedShipDate = expectedShipDate;
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public String getOrderId() {
        return orderId;
    }
    
    public String getOrderLineId() {
        return orderLineId;
    }
    
    public String getSku() {
        return sku;
    }
    
    public Integer getQuantityNeeded() {
        return quantityNeeded;
    }
    
    public String getVendorId() {
        return vendorId;
    }
    
    public ProcurementStatus getStatus() {
        return status;
    }
    
    public ZonedDateTime getExpectedShipDate() {
        return expectedShipDate;
    }
    
    public ZonedDateTime getCreatedAt() {
        return createdAt;
    }
    
    public ZonedDateTime getCompletedAt() {
        return completedAt;
    }
}
