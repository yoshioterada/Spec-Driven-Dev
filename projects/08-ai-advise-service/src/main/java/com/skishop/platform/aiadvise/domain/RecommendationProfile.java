package com.skishop.platform.aiadvise.domain;

import com.github.f4b6a3.ulid.Ulid;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * RecommendationProfile entity - stores customer feature vectors and preferences
 * for AI-powered recommendation generation.
 */
@Entity
@Table(name = "feature_profile", schema = "aiadv",
       uniqueConstraints = @UniqueConstraint(columnNames = "customer_hash"))
@EntityListeners(AuditingEntityListener.class)
public class RecommendationProfile {

    @Id
    @Column(length = 26, nullable = false)
    private String id;

    @Column(name = "customer_hash", length = 26, nullable = false)
    private String customerHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preference_weights", columnDefinition = "jsonb")
    private Map<String, Double> preferenceWeights = new HashMap<>();

    @Column(name = "embedding", columnDefinition = "bytea")
    private byte[] embedding;

    @Column(name = "embedding_model", length = 100)
    private String embeddingModel;

    @Column(length = 50)
    private String tier;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected RecommendationProfile() {
    }

    public RecommendationProfile(String customerHash) {
        this.id = Ulid.fast().toString();
        this.customerHash = customerHash;
        this.tier = "STANDARD";
    }

    public void updatePreferenceWeight(String key, Double weight) {
        if (this.preferenceWeights == null) {
            this.preferenceWeights = new HashMap<>();
        }
        this.preferenceWeights.put(key, weight);
    }

    public void setEmbedding(byte[] embedding, String model) {
        this.embedding = embedding;
        this.embeddingModel = model;
    }

    public void updateTier(String tier) {
        this.tier = tier;
    }

    // Getters
    public String getId() {
        return id;
    }

    public String getCustomerHash() {
        return customerHash;
    }

    public Map<String, Double> getPreferenceWeights() {
        return preferenceWeights;
    }

    public byte[] getEmbedding() {
        return embedding;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public String getTier() {
        return tier;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
