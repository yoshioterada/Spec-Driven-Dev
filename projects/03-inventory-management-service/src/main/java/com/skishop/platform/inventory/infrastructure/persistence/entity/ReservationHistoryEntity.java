package com.skishop.platform.inventory.infrastructure.persistence.entity;

import com.skishop.platform.inventory.domain.model.ReservationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "reservation_history", schema = "inventory")
public class ReservationHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "reservation_id", nullable = false)
    private ReservationEntity reservation;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ReservationStatus status;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "actor_hash", length = 128)
    private String actorHash;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected ReservationHistoryEntity() {
        // JPA
    }

    public ReservationHistoryEntity(
            String id,
            ReservationEntity reservation,
            ReservationStatus status,
            int quantity,
            String reason,
            String actorHash,
            OffsetDateTime occurredAt,
            OffsetDateTime createdAt) {
        this.id = id;
        this.reservation = reservation;
        this.status = status;
        this.quantity = quantity;
        this.reason = reason;
        this.actorHash = actorHash;
        this.occurredAt = occurredAt;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public ReservationEntity getReservation() {
        return reservation;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public int getQuantity() {
        return quantity;
    }

    public String getReason() {
        return reason;
    }

    public String getActorHash() {
        return actorHash;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
