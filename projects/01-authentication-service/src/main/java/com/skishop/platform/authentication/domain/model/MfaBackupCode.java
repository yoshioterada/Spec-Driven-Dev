package com.skishop.platform.authentication.domain.model;

import com.skishop.platform.authentication.domain.support.UlidGenerator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "mfa_backup_code", schema = "auth")
public class MfaBackupCode extends AuditableEntity {

    @Id
    @Column(name = "backup_code_id", length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "method_id", nullable = false)
    private MfaMethod method;

    @Column(name = "code_hash", length = 128, nullable = false)
    private String codeHash;

    @Column(name = "used", nullable = false)
    private boolean used;

    @Column(name = "used_at")
    private Instant usedAt;

    @PrePersist
    void ensureId() {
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

    public MfaMethod getMethod() {
        return method;
    }

    public void setMethod(MfaMethod method) {
        this.method = method;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    public boolean isUsed() {
        return used;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public void markUsed(Instant usedAt) {
        this.used = true;
        this.usedAt = usedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        MfaBackupCode that = (MfaBackupCode) o;
        if (this.id != null && that.id != null) {
            return Objects.equals(this.id, that.id);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return this.id != null ? this.id.hashCode() : System.identityHashCode(this);
    }
}
