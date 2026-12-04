package com.kinetic.workspace.repository;

import com.kinetic.workspace.domain.WorkspaceMembership;
import com.kinetic.workspace.security.WorkspaceRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceMembershipRepository extends JpaRepository<WorkspaceMembership, UUID> {

    Optional<WorkspaceMembership> findByWorkspaceIdAndUserId(UUID workspaceId, UUID userId);

    List<WorkspaceMembership> findAllByWorkspaceId(UUID workspaceId);

    List<WorkspaceMembership> findAllByUserId(UUID userId);

    long countByWorkspaceIdAndRole(UUID workspaceId, WorkspaceRole role);

    @Query("""
            select case when count(a) > 0 then true else false end
            from WorkspaceMembership a
            join WorkspaceMembership b on a.workspaceId = b.workspaceId
            where a.userId = :userA and b.userId = :userB
            """)
    boolean existsSharedWorkspace(@Param("userA") UUID userA, @Param("userB") UUID userB);
}
