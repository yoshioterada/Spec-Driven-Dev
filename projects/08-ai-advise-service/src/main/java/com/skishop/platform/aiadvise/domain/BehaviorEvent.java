package com.skishop.platform.aiadvise.domain;

import com.github.f4b6a3.ulid.Ulid;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * BehaviorEvent entity - captures time-series user interactions
 * that feed recommendation profiling and retraining.
 */
@Entity
@Table(name = "behavior_event", schema = "aiadv",
       indexes = {
           @Index(name = "idx_behavior_profile_occurred", columnList = "profile_id,occurred_at DESC")
       })
@EntityListeners(AuditingEntityListener.class)
public class BehaviorEvent {

    @Id
    @Column(length = 26, nullable = false)
    private String id;

    @Column(name = "profile_id", length = 26, nullable = false)
    private String profileId;

    @Column(length = 50, nullable = false)
    private String type;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, String> attributes = new HashMap<>();

    @CreatedDate
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected BehaviorEvent() {
    }

    public BehaviorEvent(String profileId, String type) {
        this.id = Ulid.fast().toString();
        this.profileId = profileId;
        this.type = type;
    }

    public void addAttribute(String key, String value) {
        if (this.attributes == null) {
            this.attributes = new HashMap<>();
        }
        this.attributes.put(key, value);
    }

    // Getters
    public String getId() {
        return id;
    }

    public String getProfileId() {
        return profileId;
    }

    public String getType() {
        return type;
    }

    public Map<String, String> getAttributes() {
        return attributes;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
