package com.kinetic.invitation.api;

import com.kinetic.invitation.domain.InvitationStatus;
import com.kinetic.invitation.domain.WorkspaceInvitation;
import com.kinetic.workspace.security.WorkspaceRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public final class InvitationDtos {

    private InvitationDtos() {
    }

    public record Create(
            @NotBlank(message = "Email is required")
            @Email(message = "Valid email address is required")
            String email,

            @NotNull(message = "Role is required")
            WorkspaceRole role
    ) {
    }

    public record AdminView(
            UUID id,
            UUID workspaceId,
            String email,
            WorkspaceRole role,
            UUID invitedBy,
            String inviterName,
            String inviterAvatarUrl,
            InvitationStatus status,
            Instant createdAt,
            Instant expiresAt,
            Instant acceptedAt,
            Instant revokedAt
    ) {
        public static AdminView of(WorkspaceInvitation invitation, String inviterName, String inviterAvatarUrl) {
            return new AdminView(
                    invitation.id(),
                    invitation.workspaceId(),
                    invitation.email(),
                    invitation.role(),
                    invitation.invitedBy(),
                    inviterName,
                    inviterAvatarUrl,
                    invitation.status(),
                    invitation.createdAt(),
                    invitation.expiresAt(),
                    invitation.acceptedAt(),
                    invitation.revokedAt()
            );
        }
    }

    public record PublicView(
            UUID id,
            UUID workspaceId,
            String workspaceName,
            String inviterName,
            String email,
            WorkspaceRole role,
            InvitationStatus status,
            Instant expiresAt
    ) {
        public static PublicView of(WorkspaceInvitation invitation, String workspaceName, String inviterName) {
            return new PublicView(
                    invitation.id(),
                    invitation.workspaceId(),
                    workspaceName,
                    inviterName,
                    invitation.email(),
                    invitation.role(),
                    invitation.status(),
                    invitation.expiresAt()
            );
        }
    }

    public record AcceptResponse(
            UUID workspaceId,
            WorkspaceRole role
    ) {
    }

    public record TokenRequest(
            @NotBlank(message = "Invitation token is required")
            String token
    ) {
    }
}
