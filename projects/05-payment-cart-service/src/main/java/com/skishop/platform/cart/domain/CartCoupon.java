package com.skishop.platform.cart.domain;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * CartCoupon - represents an applied coupon in the cart.
 */
@Entity
@Table(name = "cart_coupon", indexes = {
        @Index(name = "idx_cart_coupon_cart", columnList = "cart_id"),
        @Index(name = "idx_cart_coupon_code", columnList = "cart_id, coupon_code")
})
@EntityListeners(AuditingEntityListener.class)
public class CartCoupon {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id", nullable = false)
    private Cart cart;

    @Column(name = "coupon_code", nullable = false, length = 50)
    private String couponCode;

    @Column(name = "discount_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal discountAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CouponStatus status;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected CartCoupon() {
        // JPA constructor
    }

    public CartCoupon(String id, String couponCode, BigDecimal discountAmount) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.couponCode = Objects.requireNonNull(couponCode, "couponCode must not be null");
        this.discountAmount = Objects.requireNonNull(discountAmount, "discountAmount must not be null");
        this.status = CouponStatus.APPLIED;
    }

    // Getters and setters

    public String getId() {
        return id;
    }

    public Cart getCart() {
        return cart;
    }

    public void setCart(Cart cart) {
        this.cart = cart;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public void setDiscountAmount(BigDecimal discountAmount) {
        this.discountAmount = discountAmount;
    }

    public CouponStatus getStatus() {
        return status;
    }

    public void setStatus(CouponStatus status) {
        this.status = status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CartCoupon)) return false;
        CartCoupon that = (CartCoupon) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
