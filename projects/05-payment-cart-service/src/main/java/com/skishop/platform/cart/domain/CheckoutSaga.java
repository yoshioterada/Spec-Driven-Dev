package com.skishop.platform.cart.domain;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * CheckoutSaga - represents a saga orchestrating the checkout process.
 * Tracks the state of payment authorization, inventory reservation, and order creation.
 */
@Entity
@Table(name = "checkout_saga", indexes = {
        @Index(name = "idx_checkout_saga_cart", columnList = "cart_id"),
        @Index(name = "idx_checkout_saga_status", columnList = "status, created_at"),
        @Index(name = "idx_checkout_saga_token", columnList = "checkout_token")
})
@EntityListeners(AuditingEntityListener.class)
public class CheckoutSaga {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @Column(name = "cart_id", nullable = false, length = 26)
    private String cartId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SagaStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_step", nullable = false, length = 50)
    private SagaStep currentStep;

    @Column(name = "payment_intent_id", length = 100)
    private String paymentIntentId;

    @Column(name = "inventory_reservation_id", length = 26)
    private String inventoryReservationId;

    @Column(name = "checkout_token", nullable = false, length = 100)
    private String checkoutToken;

    @Column(name = "correlation_id", nullable = false, length = 100)
    private String correlationId;

    @Column(name = "retry_count", nullable = false)
    private Integer retryCount;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    protected CheckoutSaga() {
        // JPA constructor
    }

    public CheckoutSaga(String id, String cartId, String checkoutToken, String correlationId) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.cartId = Objects.requireNonNull(cartId, "cartId must not be null");
        this.checkoutToken = Objects.requireNonNull(checkoutToken, "checkoutToken must not be null");
        this.correlationId = Objects.requireNonNull(correlationId, "correlationId must not be null");
        this.status = SagaStatus.STARTED;
        this.currentStep = SagaStep.VALIDATING_CART;
        this.retryCount = 0;
    }

    // Getters and setters

    public String getId() {
        return id;
    }

    public String getCartId() {
        return cartId;
    }

    public SagaStatus getStatus() {
        return status;
    }

    public void setStatus(SagaStatus status) {
        this.status = status;
    }

    public SagaStep getCurrentStep() {
        return currentStep;
    }

    public void setCurrentStep(SagaStep currentStep) {
        this.currentStep = currentStep;
    }

    public String getPaymentIntentId() {
        return paymentIntentId;
    }

    public void setPaymentIntentId(String paymentIntentId) {
        this.paymentIntentId = paymentIntentId;
    }

    public String getInventoryReservationId() {
        return inventoryReservationId;
    }

    public void setInventoryReservationId(String inventoryReservationId) {
        this.inventoryReservationId = inventoryReservationId;
    }

    public String getCheckoutToken() {
        return checkoutToken;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void incrementRetryCount() {
        this.retryCount++;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(OffsetDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public void complete() {
        this.status = SagaStatus.COMPLETED;
        this.completedAt = OffsetDateTime.now();
    }

    public void fail(String error) {
        this.status = SagaStatus.FAILED;
        this.lastError = error;
        this.completedAt = OffsetDateTime.now();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CheckoutSaga)) return false;
        CheckoutSaga that = (CheckoutSaga) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
