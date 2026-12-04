package com.kinetic.workspace.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.kinetic.media.api.MediaUrls;
import com.kinetic.workspace.domain.Workspace;
import com.kinetic.workspace.domain.WorkspaceMembership;
import com.kinetic.workspace.security.WorkspaceRole;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class WorkspaceDtos {

    private WorkspaceDtos() {
    }

    public record Create(
            @NotBlank
            @Size(max = 100)
            String name
    ) {
    }

    public record Update(
            @NotBlank
            @Size(max = 100)
            String name
    ) {
    }

    public record BrandingUpdate(
            @NotBlank(message = "Workspace name is required")
            @Size(max = 100, message = "Workspace name must be at most 100 characters")
            String name,

            @Size(max = 500, message = "Workspace description must be at most 500 characters")
            String description
    ) {
        @JsonIgnore
        @AssertTrue(message = "Workspace name must not contain control characters")
        public boolean isNameValid() {
            if (name == null) {
                return true;
            }
            String trimmed = name.trim();
            if (trimmed.isEmpty() || trimmed.length() > 100) {
                return false;
            }
            for (int i = 0; i < trimmed.length(); i++) {
                if (Character.isISOControl(trimmed.charAt(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    public record MemberChange(
            UUID userId,
            String email,
            @NotNull
            WorkspaceRole role
    ) {
        public MemberChange(UUID userId, WorkspaceRole role) {
            this(userId, null, role);
        }
    }

    public record Member(
            UUID userId,
            String displayName,
            String avatarUrl,
            WorkspaceRole role
    ) {
        public static Member of(WorkspaceMembership membership) {
            return new Member(membership.userId(), null, null, membership.role());
        }

        public static Member of(WorkspaceMembership membership, String displayName, String avatarUrl) {
            return new Member(membership.userId(), displayName, avatarUrl, membership.role());
        }
    }

    public record View(
            UUID id,
            String name,
            String description,
            String logoUrl,
            UUID createdBy,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static View of(Workspace workspace) {
            return new View(
                    workspace.id(),
                    workspace.name(),
                    workspace.description(),
                    MediaUrls.workspaceLogoUrl(workspace.id(), workspace.logoMediaId()),
                    workspace.createdBy(),
                    workspace.createdAt(),
                    workspace.updatedAt()
            );
        }
    }
}
