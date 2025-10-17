package com.skishop.platform.aiadvise.domain;

import com.github.f4b6a3.ulid.Ulid;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * FeedbackMessage entity - captures user or staff feedback about recommendations
 * with sentiment classification for profile refinement.
 */
@Entity
@Table(name = "feedback_message",
       indexes = {
           @Index(name = "idx_feedback_recommendation", columnList = "recommendation_id"),
           @Index(name = "idx_feedback_created", columnList = "created_at DESC")
       })
@EntityListeners(AuditingEntityListener.class)
public class FeedbackMessage {

    @Id
    @Column(length = 26, nullable = false)
    private String id;

    @Column(name = "recommendation_id", length = 26, nullable = false)
    private String recommendationId;

    @Column(name = "customer_hash", length = 64)
    private String customerHash;

    @Column(length = 20, nullable = false)
    @Enumerated(EnumType.STRING)
    private SentimentType sentiment;

    @Column(columnDefinition = "TEXT")
    private String comments;

    @Column(length = 50)
    private String channel;

    @Column(name = "action_required", nullable = false)
    private boolean actionRequired = false;

    @Column(name = "staff_reviewed", nullable = false)
    private boolean staffReviewed = false;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FeedbackMessage() {
    }

    public FeedbackMessage(String recommendationId, SentimentType sentiment) {
        this.id = Ulid.fast().toString();
        this.recommendationId = recommendationId;
        this.sentiment = sentiment;
    }

    public void setCustomerHash(String customerHash) {
        this.customerHash = customerHash;
    }

    public void setComments(String comments) {
        this.comments = comments;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public void markActionRequired() {
        this.actionRequired = true;
    }

    public void markStaffReviewed() {
        this.staffReviewed = true;
    }

    // Getters
    public String getId() {
        return id;
    }

    public String getRecommendationId() {
        return recommendationId;
    }

    public String getCustomerHash() {
        return customerHash;
    }

    public SentimentType getSentiment() {
        return sentiment;
    }

    public String getComments() {
        return comments;
    }

    public String getChannel() {
        return channel;
    }

    public boolean isActionRequired() {
        return actionRequired;
    }

    public boolean isStaffReviewed() {
        return staffReviewed;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Sentiment classification for feedback.
     */
    public enum SentimentType {
        POSITIVE,
        NEUTRAL,
        NEGATIVE,
        VERY_NEGATIVE
    }
}
