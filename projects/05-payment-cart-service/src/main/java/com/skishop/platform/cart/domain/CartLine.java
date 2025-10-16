package com.skishop.platform.cart.domain;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * CartLine - represents a single line item in the cart.
 */
@Entity
@Table(name = "cart_line", indexes = {
        @Index(name = "idx_cart_line_cart", columnList = "cart_id"),
        @Index(name = "idx_cart_line_sku", columnList = "cart_id, sku")
})
@EntityListeners(AuditingEntityListener.class)
public class CartLine {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id", nullable = false)
    private Cart cart;

    @Column(name = "sku", nullable = false, length = 50)
    private String sku;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "unit_price", precision = 12, scale = 2, nullable = false)
    private BigDecimal unitPrice;

    @Column(name = "extended_price", precision = 12, scale = 2, nullable = false)
    private BigDecimal extendedPrice;

    @Column(name = "reservation_id", length = 26)
    private String reservationId;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "cart_line_attribute", joinColumns = @JoinColumn(name = "cart_line_id"))
    @MapKeyColumn(name = "attribute_key", length = 50)
    @Column(name = "attribute_value", length = 255)
    private Map<String, String> attributes = new HashMap<>();

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected CartLine() {
        // JPA constructor
    }

    public CartLine(String id, String sku, Integer quantity, BigDecimal unitPrice) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.sku = Objects.requireNonNull(sku, "sku must not be null");
        this.quantity = Objects.requireNonNull(quantity, "quantity must not be null");
        this.unitPrice = Objects.requireNonNull(unitPrice, "unitPrice must not be null");
        this.extendedPrice = unitPrice.multiply(BigDecimal.valueOf(quantity));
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

    public String getSku() {
        return sku;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
        recalculateExtendedPrice();
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
        recalculateExtendedPrice();
    }

    public BigDecimal getExtendedPrice() {
        return extendedPrice;
    }

    public String getReservationId() {
        return reservationId;
    }

    public void setReservationId(String reservationId) {
        this.reservationId = reservationId;
    }

    public Map<String, String> getAttributes() {
        return attributes;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    private void recalculateExtendedPrice() {
        if (unitPrice != null && quantity != null) {
            this.extendedPrice = unitPrice.multiply(BigDecimal.valueOf(quantity));
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CartLine)) return false;
        CartLine cartLine = (CartLine) o;
        return Objects.equals(id, cartLine.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
