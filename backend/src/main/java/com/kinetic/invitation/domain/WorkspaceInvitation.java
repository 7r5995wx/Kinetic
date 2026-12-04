package com.kinetic.invitation.domain;

import com.kinetic.workspace.security.WorkspaceRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workspace_invitations")
public class WorkspaceInvitation {

    @Id
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "email_normalized", nullable = false, length = 255)
    private String emailNormalized;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkspaceRole role;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "invited_by", nullable = false)
    private UUID invitedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InvitationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "accepted_by")
    private UUID acceptedBy;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_by")
    private UUID revokedBy;

    @Version
    @Column(nullable = false)
    private Long version;

    protected WorkspaceInvitation() {
    }

    public static WorkspaceInvitation create(
            UUID workspaceId,
            String email,
            String emailNormalized,
            WorkspaceRole role,
            String tokenHash,
            UUID invitedBy,
            Instant expiresAt
    ) {
        WorkspaceInvitation invitation = new WorkspaceInvitation();
        invitation.id = UUID.randomUUID();
        invitation.workspaceId = workspaceId;
        invitation.email = email;
        invitation.emailNormalized = emailNormalized;
        invitation.role = role;
        invitation.tokenHash = tokenHash;
        invitation.invitedBy = invitedBy;
        invitation.status = InvitationStatus.PENDING;
        invitation.createdAt = Instant.now();
        invitation.expiresAt = expiresAt;
        return invitation;
    }

    public boolean isPending() {
        return status == InvitationStatus.PENDING && Instant.now().isBefore(expiresAt);
    }

    public boolean isExpired() {
        return status == InvitationStatus.EXPIRED || (status == InvitationStatus.PENDING && !Instant.now().isBefore(expiresAt));
    }

    public void accept(UUID userId) {
        if (!isPending()) {
            throw new IllegalStateException("Invitation is not in a valid pending state to accept");
        }
        this.status = InvitationStatus.ACCEPTED;
        this.acceptedAt = Instant.now();
        this.acceptedBy = userId;
    }

    public void revoke(UUID userId) {
        if (status != InvitationStatus.PENDING) {
            throw new IllegalStateException("Only pending invitations can be revoked");
        }
        this.status = InvitationStatus.REVOKED;
        this.revokedAt = Instant.now();
        this.revokedBy = userId;
    }

    public void refresh(String newTokenHash, Instant newExpiresAt) {
        this.tokenHash = newTokenHash;
        this.expiresAt = newExpiresAt;
        this.status = InvitationStatus.PENDING;
        this.revokedAt = null;
        this.revokedBy = null;
    }

    public void markExpired() {
        if (status == InvitationStatus.PENDING && !Instant.now().isBefore(expiresAt)) {
            this.status = InvitationStatus.EXPIRED;
        }
    }

    public UUID id() {
        return id;
    }

    public UUID workspaceId() {
        return workspaceId;
    }

    public String email() {
        return email;
    }

    public String emailNormalized() {
        return emailNormalized;
    }

    public WorkspaceRole role() {
        return role;
    }

    public String tokenHash() {
        return tokenHash;
    }

    public UUID invitedBy() {
        return invitedBy;
    }

    public InvitationStatus status() {
        if (status == InvitationStatus.PENDING && !Instant.now().isBefore(expiresAt)) {
            return InvitationStatus.EXPIRED;
        }
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant acceptedAt() {
        return acceptedAt;
    }

    public UUID acceptedBy() {
        return acceptedBy;
    }

    public Instant revokedAt() {
        return revokedAt;
    }

    public UUID revokedBy() {
        return revokedBy;
    }

    public Long version() {
        return version;
    }
}
