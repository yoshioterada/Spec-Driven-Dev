package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "bundle_component", schema = "inventory")
public class BundleComponentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bundle_id", nullable = false)
    private BundleEntity bundle;

    @Column(name = "component_sku", nullable = false, length = 64)
    private String componentSku;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected BundleComponentEntity() {
        // JPA
    }

    public BundleComponentEntity(
            String id, BundleEntity bundle, String componentSku, int quantity, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        this.id = id;
        this.bundle = bundle;
        this.componentSku = componentSku;
        this.quantity = quantity;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public BundleEntity getBundle() {
        return bundle;
    }

    public String getComponentSku() {
        return componentSku;
    }

    public int getQuantity() {
        return quantity;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void updateQuantity(int quantity, OffsetDateTime timestamp) {
        this.quantity = quantity;
        this.updatedAt = timestamp;
    }
}
