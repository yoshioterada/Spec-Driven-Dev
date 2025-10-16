package com.skishop.platform.product.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "sync_checkpoint", schema = "product")
public class SyncCheckpointEntity {

    @Id
    private String id;

    @Column(name = "last_processed_event_id")
    private String lastProcessedEventId;

    @Column(name = "last_payload_checksum")
    private String lastPayloadChecksum;

    @Column(name = "last_processed_at")
    private OffsetDateTime lastProcessedAt;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getLastProcessedEventId() {
        return lastProcessedEventId;
    }

    public void setLastProcessedEventId(String lastProcessedEventId) {
        this.lastProcessedEventId = lastProcessedEventId;
    }

    public String getLastPayloadChecksum() {
        return lastPayloadChecksum;
    }

    public void setLastPayloadChecksum(String lastPayloadChecksum) {
        this.lastPayloadChecksum = lastPayloadChecksum;
    }

    public OffsetDateTime getLastProcessedAt() {
        return lastProcessedAt;
    }

    public void setLastProcessedAt(OffsetDateTime lastProcessedAt) {
        this.lastProcessedAt = lastProcessedAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
