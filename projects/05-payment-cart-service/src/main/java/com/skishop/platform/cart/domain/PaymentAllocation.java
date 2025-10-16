package com.skishop.platform.cart.domain;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * PaymentAllocation - represents a split payment allocation.
 * Supports multi-tender checkout with loyalty points, gift cards, and credit cards.
 */
@Entity
@Table(name = "payment_allocation", indexes = {
        @Index(name = "idx_payment_allocation_cart", columnList = "cart_id"),
        @Index(name = "idx_payment_allocation_saga", columnList = "checkout_saga_id")
})
@EntityListeners(AuditingEntityListener.class)
public class PaymentAllocation {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @Column(name = "cart_id", nullable = false, length = 26)
    private String cartId;

    @Column(name = "checkout_saga_id", length = 26)
    private String checkoutSagaId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 30)
    private PaymentMethod paymentMethod;

    @Column(name = "amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal amount;

    @Column(name = "payment_token", length = 255)
    private String paymentToken;

    @Column(name = "loyalty_transaction_id", length = 100)
    private String loyaltyTransactionId;

    @Column(name = "gift_card_number", length = 50)
    private String giftCardNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private AllocationStatus status;

    @Column(name = "authorization_code", length = 100)
    private String authorizationCode;

    @Column(name = "authorized_at")
    private OffsetDateTime authorizedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected PaymentAllocation() {
        // JPA constructor
    }

    public PaymentAllocation(String id, String cartId, PaymentMethod paymentMethod, BigDecimal amount) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.cartId = Objects.requireNonNull(cartId, "cartId must not be null");
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod must not be null");
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.status = AllocationStatus.PENDING;
    }

    // Getters and setters

    public String getId() {
        return id;
    }

    public String getCartId() {
        return cartId;
    }

    public String getCheckoutSagaId() {
        return checkoutSagaId;
    }

    public void setCheckoutSagaId(String checkoutSagaId) {
        this.checkoutSagaId = checkoutSagaId;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getPaymentToken() {
        return paymentToken;
    }

    public void setPaymentToken(String paymentToken) {
        this.paymentToken = paymentToken;
    }

    public String getLoyaltyTransactionId() {
        return loyaltyTransactionId;
    }

    public void setLoyaltyTransactionId(String loyaltyTransactionId) {
        this.loyaltyTransactionId = loyaltyTransactionId;
    }

    public String getGiftCardNumber() {
        return giftCardNumber;
    }

    public void setGiftCardNumber(String giftCardNumber) {
        this.giftCardNumber = giftCardNumber;
    }

    public AllocationStatus getStatus() {
        return status;
    }

    public void setStatus(AllocationStatus status) {
        this.status = status;
    }

    public String getAuthorizationCode() {
        return authorizationCode;
    }

    public void setAuthorizationCode(String authorizationCode) {
        this.authorizationCode = authorizationCode;
    }

    public OffsetDateTime getAuthorizedAt() {
        return authorizedAt;
    }

    public void setAuthorizedAt(OffsetDateTime authorizedAt) {
        this.authorizedAt = authorizedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void authorize(String authCode) {
        this.status = AllocationStatus.AUTHORIZED;
        this.authorizationCode = authCode;
        this.authorizedAt = OffsetDateTime.now();
    }

    public void fail() {
        this.status = AllocationStatus.FAILED;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PaymentAllocation)) return false;
        PaymentAllocation that = (PaymentAllocation) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
