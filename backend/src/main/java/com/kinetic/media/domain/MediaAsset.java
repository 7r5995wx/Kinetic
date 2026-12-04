package com.kinetic.media.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "media_assets")
public class MediaAsset {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private MediaPurpose purpose;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "uploaded_by", nullable = false)
    private UUID uploadedBy;

    @Column(name = "content_type", nullable = false, length = 64)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(nullable = false)
    private int width;

    @Column(nullable = false)
    private int height;

    @Column(name = "content", nullable = false)
    private byte[] content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MediaAsset() {
    }

    public MediaAsset(
            UUID id,
            MediaPurpose purpose,
            UUID ownerId,
            UUID uploadedBy,
            String contentType,
            long sizeBytes,
            int width,
            int height,
            byte[] content,
            Instant createdAt
    ) {
        this.id = id;
        this.purpose = purpose;
        this.ownerId = ownerId;
        this.uploadedBy = uploadedBy;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.width = width;
        this.height = height;
        this.content = content;
        this.createdAt = createdAt;
    }

    public UUID id() {
        return id;
    }

    public MediaPurpose purpose() {
        return purpose;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public UUID uploadedBy() {
        return uploadedBy;
    }

    public String contentType() {
        return contentType;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public byte[] content() {
        return content;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
