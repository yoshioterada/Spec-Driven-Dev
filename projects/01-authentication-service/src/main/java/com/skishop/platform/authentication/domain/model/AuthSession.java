package com.skishop.platform.authentication.domain.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.skishop.platform.authentication.domain.support.UlidGenerator;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Entity
@Table(name = "session", schema = "auth")
public class AuthSession extends AuditableEntity {

    @Id
    @Column(name = "session_id", length = 26, nullable = false, updatable = false)
    private String id;

    @Column(name = "user_id", length = 26, nullable = false)
    private String userId;

    @Column(name = "device_hash", length = 128, nullable = false)
    private String deviceHash;

    private static final Logger log = LoggerFactory.getLogger(AuthSession.class);
    private static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder()
        .findAndAddModules()
        .build();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "scopes_json", nullable = false, columnDefinition = "jsonb")
    private String scopesJson = "[]";

    @Transient
    private Set<String> scopes = new LinkedHashSet<>();

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked", nullable = false)
    private boolean revoked = false;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoke_reason")
    private String revokeReason;

    @OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<RefreshToken> refreshTokens = new LinkedHashSet<>();

    private void ensureId() {
        if (this.id == null) {
            this.id = UlidGenerator.nextUlid();
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getDeviceHash() {
        return deviceHash;
    }

    public void setDeviceHash(String deviceHash) {
        this.deviceHash = deviceHash;
    }

    public Set<String> getScopes() {
        return Collections.unmodifiableSet(scopes);
    }

    public void setScopes(Set<String> scopes) {
        this.scopes = scopes == null ? new LinkedHashSet<>() : new LinkedHashSet<>(scopes);
        updateScopesJson();
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public void setIssuedAt(Instant issuedAt) {
        this.issuedAt = issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public void revoke(String reason, Instant revokedAt) {
        this.revoked = true;
        this.revokeReason = reason;
        this.revokedAt = revokedAt;
    }

    public void markActive() {
        this.revoked = false;
        this.revokeReason = null;
        this.revokedAt = null;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevokeReason() {
        return revokeReason;
    }

    public Set<RefreshToken> getRefreshTokens() {
        return Collections.unmodifiableSet(refreshTokens);
    }

    public void addRefreshToken(RefreshToken refreshToken) {
        Objects.requireNonNull(refreshToken, "refreshToken must not be null");
        refreshToken.setSession(this);
        this.refreshTokens.add(refreshToken);
    }

    public void removeRefreshToken(RefreshToken refreshToken) {
        if (refreshToken != null) {
            refreshToken.setSession(null);
            this.refreshTokens.remove(refreshToken);
        }
    }

    @PostLoad
    void loadScopes() {
        this.scopes = deserializeScopes(this.scopesJson);
    }

    @PrePersist
    void onPrePersist() {
        ensureId();
        updateScopesJson();
    }

    @PreUpdate
    void onPreUpdate() {
        updateScopesJson();
    }

    private void updateScopesJson() {
        this.scopesJson = serializeScopes(this.scopes);
    }

    private static Set<String> deserializeScopes(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashSet<>();
        }
        try {
            Set<String> parsed = OBJECT_MAPPER.readValue(json,
                    OBJECT_MAPPER.getTypeFactory().constructCollectionType(Set.class, String.class));
            return new LinkedHashSet<>(parsed);
        } catch (Exception e) {
            log.warn("Failed to deserialize session scopes JSON: {}", e.getMessage());
            throw new IllegalStateException("Unable to deserialize session scopes JSON", e);
        }
    }

    private static String serializeScopes(Set<String> scopes) {
        Set<String> safeScopes = scopes == null ? Collections.emptySet() : scopes;
        try {
            return OBJECT_MAPPER.writeValueAsString(safeScopes);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize session scopes: {}", e.getMessage());
            throw new IllegalStateException("Unable to serialize session scopes", e);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        AuthSession that = (AuthSession) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
