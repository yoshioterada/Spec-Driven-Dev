package com.skishop.platform.cart.domain;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Cart aggregate - represents a shopping cart with line items, coupons, and payment allocations.
 * Enforces consistency boundary for cart operations with optimistic locking.
 */
@Entity
@Table(name = "cart", indexes = {
        @Index(name = "idx_cart_user_channel", columnList = "user_id, channel"),
        @Index(name = "idx_cart_status_updated", columnList = "status, updated_at")
})
@EntityListeners(AuditingEntityListener.class)
public class Cart {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @Column(name = "user_id", nullable = false, length = 26)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20)
    private Channel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CartStatus status;

    @Column(name = "merchandise_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal merchandiseTotal;

    @Column(name = "discount_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal discountTotal;

    @Column(name = "tax_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal taxTotal;

    @Column(name = "payable_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal payableTotal;

    @Column(name = "fraud_score", precision = 3, scale = 2)
    private BigDecimal fraudScore;

    @Column(name = "is_express_checkout", nullable = false)
    private Boolean isExpressCheckout = false;

    @Column(name = "express_checkout_token", length = 100)
    private String expressCheckoutToken;

    @Column(name = "abandoned_at")
    private OffsetDateTime abandonedAt;

    @Column(name = "recovery_email_sent_at")
    private OffsetDateTime recoveryEmailSentAt;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CartLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CartCoupon> coupons = new ArrayList<>();

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CartPayment> payments = new ArrayList<>();

    protected Cart() {
        // JPA constructor
    }

    public Cart(String id, String userId, Channel channel) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        this.channel = Objects.requireNonNull(channel, "channel must not be null");
        this.status = CartStatus.ACTIVE;
        this.merchandiseTotal = BigDecimal.ZERO;
        this.discountTotal = BigDecimal.ZERO;
        this.taxTotal = BigDecimal.ZERO;
        this.payableTotal = BigDecimal.ZERO;
    }

    // Getters and setters

    public String getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public Channel getChannel() {
        return channel;
    }

    public CartStatus getStatus() {
        return status;
    }

    public void setStatus(CartStatus status) {
        this.status = status;
    }

    public BigDecimal getMerchandiseTotal() {
        return merchandiseTotal;
    }

    public void setMerchandiseTotal(BigDecimal merchandiseTotal) {
        this.merchandiseTotal = merchandiseTotal;
    }

    public BigDecimal getDiscountTotal() {
        return discountTotal;
    }

    public void setDiscountTotal(BigDecimal discountTotal) {
        this.discountTotal = discountTotal;
    }

    public BigDecimal getTaxTotal() {
        return taxTotal;
    }

    public void setTaxTotal(BigDecimal taxTotal) {
        this.taxTotal = taxTotal;
    }

    public BigDecimal getPayableTotal() {
        return payableTotal;
    }

    public void setPayableTotal(BigDecimal payableTotal) {
        this.payableTotal = payableTotal;
    }

    public Integer getVersion() {
        return version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public List<CartLine> getLines() {
        return lines;
    }

    public List<CartCoupon> getCoupons() {
        return coupons;
    }

    public List<CartPayment> getPayments() {
        return payments;
    }

    public BigDecimal getFraudScore() {
        return fraudScore;
    }

    public void setFraudScore(BigDecimal fraudScore) {
        this.fraudScore = fraudScore;
    }

    public Boolean getIsExpressCheckout() {
        return isExpressCheckout;
    }

    public void setIsExpressCheckout(Boolean isExpressCheckout) {
        this.isExpressCheckout = isExpressCheckout;
    }

    public String getExpressCheckoutToken() {
        return expressCheckoutToken;
    }

    public void setExpressCheckoutToken(String expressCheckoutToken) {
        this.expressCheckoutToken = expressCheckoutToken;
    }

    public OffsetDateTime getAbandonedAt() {
        return abandonedAt;
    }

    public void setAbandonedAt(OffsetDateTime abandonedAt) {
        this.abandonedAt = abandonedAt;
    }

    public OffsetDateTime getRecoveryEmailSentAt() {
        return recoveryEmailSentAt;
    }

    public void setRecoveryEmailSentAt(OffsetDateTime recoveryEmailSentAt) {
        this.recoveryEmailSentAt = recoveryEmailSentAt;
    }

    // Business methods

    public void addLine(CartLine line) {
        lines.add(line);
        line.setCart(this);
    }

    public void removeLine(CartLine line) {
        lines.remove(line);
        line.setCart(null);
    }

    public void addCoupon(CartCoupon coupon) {
        coupons.add(coupon);
        coupon.setCart(this);
    }

    public void removeCoupon(CartCoupon coupon) {
        coupons.remove(coupon);
        coupon.setCart(null);
    }

    public void addPayment(CartPayment payment) {
        payments.add(payment);
        payment.setCart(this);
    }

    public void removePayment(CartPayment payment) {
        payments.remove(payment);
        payment.setCart(null);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Cart)) return false;
        Cart cart = (Cart) o;
        return Objects.equals(id, cart.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
