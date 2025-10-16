package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;

import java.util.Objects;

@Entity
@Table(name = "shipment_package")
public class ShipmentPackage {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipment_id", nullable = false)
    private OrderShipment shipment;
    
    @Column(name = "order_line_id", nullable = false, length = 26)
    private String orderLineId;
    
    @Column(nullable = false)
    private Integer quantity;
    
    @Column(name = "package_number", length = 50)
    private String packageNumber;
    
    protected ShipmentPackage() {
        // JPA
    }
    
    public ShipmentPackage(String orderLineId, Integer quantity, String packageNumber) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.orderLineId = Objects.requireNonNull(orderLineId, "Order line ID cannot be null");
        this.quantity = Objects.requireNonNull(quantity, "Quantity cannot be null");
        this.packageNumber = packageNumber;
    }
    
    public void setShipment(OrderShipment shipment) {
        this.shipment = shipment;
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public OrderShipment getShipment() {
        return shipment;
    }
    
    public String getOrderLineId() {
        return orderLineId;
    }
    
    public Integer getQuantity() {
        return quantity;
    }
    
    public String getPackageNumber() {
        return packageNumber;
    }
}
