package com.nexusai.document;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "documents")
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(nullable = false, length = 255)
    private String title;

    /** A server-generated name. The uploaded file name never touches the file system. */
    @Column(name = "storage_key", nullable = false, updatable = false, length = 500)
    private String storageKey;

    @Column(nullable = false, updatable = false, length = 64)
    private String sha256;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DocumentCategory category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Visibility visibility;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private DocumentStatus status = DocumentStatus.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Only meaningful while visibility is SHARED. */
    @ElementCollection
    @CollectionTable(name = "document_permissions", joinColumns = @JoinColumn(name = "document_id"))
    @Column(name = "user_id", nullable = false)
    private Set<UUID> sharedWith = new HashSet<>();

    protected Document() {
    }

    public Document(UUID ownerId, String title, String storageKey, String sha256, long sizeBytes,
                    DocumentCategory category, Visibility visibility, Instant createdAt) {
        this.ownerId = ownerId;
        this.title = title;
        this.storageKey = storageKey;
        this.sha256 = sha256;
        this.sizeBytes = sizeBytes;
        this.category = category;
        this.visibility = visibility;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public String getTitle() { return title; }
    public String getStorageKey() { return storageKey; }
    public long getSizeBytes() { return sizeBytes; }
    public DocumentCategory getCategory() { return category; }
    public Visibility getVisibility() { return visibility; }
    public Set<UUID> getSharedWith() { return Set.copyOf(sharedWith); }
    public DocumentStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }

    public void markPending() {
        this.status = DocumentStatus.PENDING;
    }

    public void changeAccess(Visibility newVisibility, Set<UUID> users) {
        this.visibility = newVisibility;
        sharedWith.clear();   // leaving SHARED must not keep old grants around
        sharedWith.addAll(users);
    }
}
