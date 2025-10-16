package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;

import java.time.ZonedDateTime;
import java.util.Objects;

@Entity
@Table(name = "order_payment")
public class OrderPayment {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;
    
    @Column(name = "payment_intent_id", unique = true, nullable = false, length = 100)
    private String paymentIntentId;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private PaymentStatus status;
    
    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "currency", column = @Column(name = "amount_currency", length = 3)),
        @AttributeOverride(name = "value", column = @Column(name = "amount_value", precision = 19, scale = 4))
    })
    private Money amount;
    
    @Column(name = "authorized_at")
    private ZonedDateTime authorizedAt;
    
    @Column(name = "captured_at")
    private ZonedDateTime capturedAt;
    
    protected OrderPayment() {
        // JPA
    }
    
    public OrderPayment(String paymentIntentId, Money amount) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.paymentIntentId = Objects.requireNonNull(paymentIntentId, "Payment intent ID cannot be null");
        this.amount = Objects.requireNonNull(amount, "Amount cannot be null");
        this.status = PaymentStatus.PENDING;
    }
    
    public void setOrder(Order order) {
        this.order = order;
    }
    
    public void updateStatus(PaymentStatus newStatus) {
        this.status = newStatus;
    }
    
    public void markAuthorized(ZonedDateTime timestamp) {
        this.status = PaymentStatus.AUTHORIZED;
        this.authorizedAt = timestamp;
    }
    
    public void markCaptured(ZonedDateTime timestamp) {
        this.status = PaymentStatus.CAPTURED;
        this.capturedAt = timestamp;
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public Order getOrder() {
        return order;
    }
    
    public String getPaymentIntentId() {
        return paymentIntentId;
    }
    
    public PaymentStatus getStatus() {
        return status;
    }
    
    public Money getAmount() {
        return amount;
    }
    
    public ZonedDateTime getAuthorizedAt() {
        return authorizedAt;
    }
    
    public ZonedDateTime getCapturedAt() {
        return capturedAt;
    }
}
