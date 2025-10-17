package com.skishop.platform.aiadvise.domain;

import com.github.f4b6a3.ulid.Ulid;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * RecommendationResult entity - persists inference outputs with provenance,
 * campaigns applied, and success metrics.
 */
@Entity
@Table(name = "recommendation_result",
       indexes = {
           @Index(name = "idx_result_profile_generated", columnList = "profile_id,generated_at DESC")
       })
@EntityListeners(AuditingEntityListener.class)
public class RecommendationResult {

    @Id
    @Column(length = 26, nullable = false)
    private String id;

    @Column(name = "profile_id", length = 26, nullable = false)
    private String profileId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<String> recommendedSkuIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "justification_codes", columnDefinition = "jsonb")
    private List<String> justificationCodes = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reasoning_tokens", columnDefinition = "jsonb")
    private Map<String, Object> reasoningTokens = new HashMap<>();

    @Column(nullable = false)
    private double confidence;

    @Column(name = "campaign_applied", nullable = false)
    private boolean campaignApplied = false;

    @Column(name = "fallback_used", nullable = false)
    private boolean fallbackUsed = false;

    @Column(name = "inference_latency_ms")
    private Long inferenceLatencyMs;

    @CreatedDate
    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    protected RecommendationResult() {
    }

    public RecommendationResult(String profileId, List<String> recommendedSkuIds, double confidence) {
        this.id = Ulid.fast().toString();
        this.profileId = profileId;
        this.recommendedSkuIds = new ArrayList<>(recommendedSkuIds);
        this.confidence = confidence;
    }

    public void addJustificationCode(String code) {
        if (this.justificationCodes == null) {
            this.justificationCodes = new ArrayList<>();
        }
        this.justificationCodes.add(code);
    }

    public void setReasoningTokens(Map<String, Object> tokens) {
        this.reasoningTokens = new HashMap<>(tokens);
    }

    public void markCampaignApplied() {
        this.campaignApplied = true;
    }

    public void markFallbackUsed() {
        this.fallbackUsed = true;
    }

    public void setInferenceLatency(long latencyMs) {
        this.inferenceLatencyMs = latencyMs;
    }

    // Getters
    public String getId() {
        return id;
    }

    public String getProfileId() {
        return profileId;
    }

    public List<String> getRecommendedSkuIds() {
        return recommendedSkuIds;
    }

    public List<String> getJustificationCodes() {
        return justificationCodes;
    }

    public Map<String, Object> getReasoningTokens() {
        return reasoningTokens;
    }

    public double getConfidence() {
        return confidence;
    }

    public boolean isCampaignApplied() {
        return campaignApplied;
    }

    public boolean isFallbackUsed() {
        return fallbackUsed;
    }

    public Long getInferenceLatencyMs() {
        return inferenceLatencyMs;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }
}
