package com.skishop.platform.support.domain.entity;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.support.domain.valueobject.NoteVisibility;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Objects;

/**
 * Case Note entity representing a comment or update on a support case.
 * Notes can have different visibility levels (internal, customer, public).
 */
@Entity
@Table(name = "support_case_note", indexes = {
    @Index(name = "idx_case_note_case_created", columnList = "case_id, created_at")
})
@EntityListeners(AuditingEntityListener.class)
public class CaseNote {

    @Id
    @Column(name = "note_id", nullable = false, length = 26)
    private String noteId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "case_id", nullable = false)
    private SupportCase supportCase;

    @Column(name = "author_hash", nullable = false, length = 64)
    private String authorHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 20)
    private NoteVisibility visibility;

    @Column(name = "content", columnDefinition = "TEXT", nullable = false)
    private String content;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "blob_key", length = 255)
    private String blobKey;

    @Column(name = "created_at", nullable = false)
    @CreatedDate
    private Instant createdAt;

    protected CaseNote() {
        // JPA constructor
    }

    public CaseNote(String authorHash, NoteVisibility visibility, String content) {
        this.noteId = UlidCreator.getMonotonicUlid().toString();
        this.authorHash = Objects.requireNonNull(authorHash, "authorHash cannot be null");
        this.visibility = Objects.requireNonNull(visibility, "visibility cannot be null");
        this.content = Objects.requireNonNull(content, "content cannot be null");
    }

    // Getters and Setters
    public String getNoteId() {
        return noteId;
    }

    public SupportCase getSupportCase() {
        return supportCase;
    }

    public void setSupportCase(SupportCase supportCase) {
        this.supportCase = supportCase;
    }

    public String getAuthorHash() {
        return authorHash;
    }

    public NoteVisibility getVisibility() {
        return visibility;
    }

    public String getContent() {
        return content;
    }

    public String getContentHash() {
        return contentHash;
    }

    public void setContentHash(String contentHash) {
        this.contentHash = contentHash;
    }

    public String getBlobKey() {
        return blobKey;
    }

    public void setBlobKey(String blobKey) {
        this.blobKey = blobKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CaseNote caseNote = (CaseNote) o;
        return Objects.equals(noteId, caseNote.noteId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(noteId);
    }
}
