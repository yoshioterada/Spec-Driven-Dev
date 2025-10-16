package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;

import java.util.Objects;

@Entity
@Table(name = "order_line")
public class OrderLine {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;
    
    @Column(nullable = false, length = 100)
    private String sku;
    
    @Column(name = "reservation_id", length = 26)
    private String reservationId;
    
    @Column(nullable = false)
    private Integer quantity;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private OrderLineStatus status;
    
    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "currency", column = @Column(name = "unit_price_currency", length = 3)),
        @AttributeOverride(name = "value", column = @Column(name = "unit_price_value", precision = 19, scale = 4))
    })
    private Money unitPrice;
    
    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "currency", column = @Column(name = "discount_currency", length = 3)),
        @AttributeOverride(name = "value", column = @Column(name = "discount_value", precision = 19, scale = 4))
    })
    private Money discount;
    
    protected OrderLine() {
        // JPA
    }
    
    public OrderLine(String sku, Integer quantity, Money unitPrice, Money discount) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.sku = Objects.requireNonNull(sku, "SKU cannot be null");
        this.quantity = Objects.requireNonNull(quantity, "Quantity cannot be null");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        this.unitPrice = Objects.requireNonNull(unitPrice, "Unit price cannot be null");
        this.discount = discount != null ? discount : Money.zero(unitPrice.getCurrency());
        this.status = OrderLineStatus.PENDING;
    }
    
    public void setOrder(Order order) {
        this.order = order;
    }
    
    public void setReservationId(String reservationId) {
        this.reservationId = reservationId;
    }
    
    public void updateStatus(OrderLineStatus newStatus) {
        this.status = newStatus;
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public Order getOrder() {
        return order;
    }
    
    public String getSku() {
        return sku;
    }
    
    public String getReservationId() {
        return reservationId;
    }
    
    public Integer getQuantity() {
        return quantity;
    }
    
    public OrderLineStatus getStatus() {
        return status;
    }
    
    public Money getUnitPrice() {
        return unitPrice;
    }
    
    public Money getDiscount() {
        return discount;
    }
}
