package com.kinetic.invitation.repository;

import com.kinetic.invitation.domain.InvitationStatus;
import com.kinetic.invitation.domain.WorkspaceInvitation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceInvitationRepository extends JpaRepository<WorkspaceInvitation, UUID> {

    Optional<WorkspaceInvitation> findByTokenHash(String tokenHash);

    List<WorkspaceInvitation> findAllByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

    List<WorkspaceInvitation> findAllByWorkspaceIdAndStatusOrderByCreatedAtDesc(UUID workspaceId, InvitationStatus status);

    Optional<WorkspaceInvitation> findByWorkspaceIdAndEmailNormalizedAndStatus(UUID workspaceId, String emailNormalized, InvitationStatus status);

    Optional<WorkspaceInvitation> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
