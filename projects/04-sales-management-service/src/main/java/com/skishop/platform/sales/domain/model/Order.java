package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "order_header")
@EntityListeners(AuditingEntityListener.class)
public class Order {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @Column(name = "customer_id", nullable = false, length = 26)
    private String customerId;
    
    @Column(name = "cart_id", unique = true, length = 26)
    private String cartId;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private OrderStatus status;
    
    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "currency", column = @Column(name = "grand_total_currency", length = 3)),
        @AttributeOverride(name = "value", column = @Column(name = "grand_total_value", precision = 19, scale = 4))
    })
    private Money grandTotal;
    
    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "currency", column = @Column(name = "authorized_amount_currency", length = 3)),
        @AttributeOverride(name = "value", column = @Column(name = "authorized_amount_value", precision = 19, scale = 4))
    })
    private Money authorizedAmount;
    
    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "currency", column = @Column(name = "captured_amount_currency", length = 3)),
        @AttributeOverride(name = "value", column = @Column(name = "captured_amount_value", precision = 19, scale = 4))
    })
    private Money capturedAmount;
    
    @CreatedDate
    @Column(name = "created_at", nullable = false)
    private ZonedDateTime createdAt;
    
    @LastModifiedDate
    @Column(name = "updated_at")
    private ZonedDateTime updatedAt;
    
    @Version
    private Integer version;
    
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderLine> lines = new ArrayList<>();
    
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderPayment> payments = new ArrayList<>();
    
    protected Order() {
        // JPA
    }
    
    public Order(String customerId, String cartId, Money grandTotal) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.cartId = cartId;
        this.status = OrderStatus.PENDING;
        this.grandTotal = Objects.requireNonNull(grandTotal, "Grand total cannot be null");
        this.authorizedAmount = Money.zero(grandTotal.getCurrency());
        this.capturedAmount = Money.zero(grandTotal.getCurrency());
    }
    
    public void addLine(OrderLine line) {
        lines.add(line);
        line.setOrder(this);
    }
    
    public void addPayment(OrderPayment payment) {
        payments.add(payment);
        payment.setOrder(this);
    }
    
    public void updateStatus(OrderStatus newStatus) {
        this.status = newStatus;
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public String getCustomerId() {
        return customerId;
    }
    
    public String getCartId() {
        return cartId;
    }
    
    public OrderStatus getStatus() {
        return status;
    }
    
    public Money getGrandTotal() {
        return grandTotal;
    }
    
    public Money getAuthorizedAmount() {
        return authorizedAmount;
    }
    
    public Money getCapturedAmount() {
        return capturedAmount;
    }
    
    public ZonedDateTime getCreatedAt() {
        return createdAt;
    }
    
    public ZonedDateTime getUpdatedAt() {
        return updatedAt;
    }
    
    public Integer getVersion() {
        return version;
    }
    
    public List<OrderLine> getLines() {
        return new ArrayList<>(lines);
    }
    
    public List<OrderPayment> getPayments() {
        return new ArrayList<>(payments);
    }
    
    public void setAuthorizedAmount(Money authorizedAmount) {
        this.authorizedAmount = authorizedAmount;
    }
    
    public void setCapturedAmount(Money capturedAmount) {
        this.capturedAmount = capturedAmount;
    }
}
