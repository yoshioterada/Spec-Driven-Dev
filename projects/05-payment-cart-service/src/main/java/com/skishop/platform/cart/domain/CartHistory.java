package com.skishop.platform.cart.domain;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

/**
 * Cart History Entity - Audit trail for cart operations with JSONB state snapshots.
 * Implements Phase 2 requirement for complete audit logging.
 */
@Entity
@Table(name = "cart_history", indexes = {
        @Index(name = "idx_cart_history_cart", columnList = "cart_id"),
        @Index(name = "idx_cart_history_occurred", columnList = "occurred_at"),
        @Index(name = "idx_cart_history_actor", columnList = "actor")
})
public class CartHistory {

    @Id
    @Column(length = 26, nullable = false)
    private String id;

    @Column(name = "cart_id", length = 26, nullable = false)
    private String cartId;

    @Column(length = 50, nullable = false)
    private String action;

    @Column(length = 100, nullable = false)
    private String actor;

    @Column(name = "before_state", columnDefinition = "JSONB")
    private String beforeState;

    @Column(name = "after_state", columnDefinition = "JSONB", nullable = false)
    private String afterState;

    @Column(name = "before_hash", length = 64)
    private String beforeHash;

    @Column(name = "after_hash", length = 64, nullable = false)
    private String afterHash;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "trace_id", length = 100)
    private String traceId;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id", referencedColumnName = "id", insertable = false, updatable = false)
    private Cart cart;

    // Constructors
    public CartHistory() {
    }

    public CartHistory(String id, String cartId, String action, String actor,
                       String beforeState, String afterState, String beforeHash, String afterHash,
                       String ipAddress, String traceId, OffsetDateTime occurredAt) {
        this.id = id;
        this.cartId = cartId;
        this.action = action;
        this.actor = actor;
        this.beforeState = beforeState;
        this.afterState = afterState;
        this.beforeHash = beforeHash;
        this.afterHash = afterHash;
        this.ipAddress = ipAddress;
        this.traceId = traceId;
        this.occurredAt = occurredAt;
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getCartId() { return cartId; }
    public void setCartId(String cartId) { this.cartId = cartId; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }

    public String getBeforeState() { return beforeState; }
    public void setBeforeState(String beforeState) { this.beforeState = beforeState; }

    public String getAfterState() { return afterState; }
    public void setAfterState(String afterState) { this.afterState = afterState; }

    public String getBeforeHash() { return beforeHash; }
    public void setBeforeHash(String beforeHash) { this.beforeHash = beforeHash; }

    public String getAfterHash() { return afterHash; }
    public void setAfterHash(String afterHash) { this.afterHash = afterHash; }

    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }

    public OffsetDateTime getOccurredAt() { return occurredAt; }
    public void setOccurredAt(OffsetDateTime occurredAt) { this.occurredAt = occurredAt; }

    public Cart getCart() { return cart; }
    public void setCart(Cart cart) { this.cart = cart; }
}
