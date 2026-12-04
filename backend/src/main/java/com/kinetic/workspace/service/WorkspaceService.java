package com.kinetic.workspace.service;

import com.kinetic.activity.service.ActivityService;
import com.kinetic.foundation.error.ConflictException;
import com.kinetic.foundation.error.NotFoundException;
import com.kinetic.foundation.security.AuthenticatedUser;
import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.identity.service.EmailNormalizer;
import com.kinetic.identity.service.UserProfileLookup;
import com.kinetic.media.domain.MediaAsset;
import com.kinetic.media.domain.MediaPurpose;
import com.kinetic.media.service.ImageProcessingService;
import com.kinetic.media.service.MediaStorage;
import com.kinetic.workspace.api.WorkspaceDtos;
import com.kinetic.workspace.domain.Workspace;
import com.kinetic.workspace.domain.WorkspaceMembership;
import com.kinetic.workspace.repository.WorkspaceMembershipRepository;
import com.kinetic.workspace.repository.WorkspaceRepository;
import com.kinetic.workspace.security.WorkspaceRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkspaceService {

    private final WorkspaceRepository workspaces;
    private final WorkspaceMembershipRepository memberships;
    private final UserAccountRepository users;
    private final UserProfileLookup userLookup;
    private final AuthenticatedUser current;
    private final WorkspaceAccess access;
    private final ImageProcessingService imageProcessing;
    private final MediaStorage mediaStorage;
    private final ActivityService activityService;

    public WorkspaceService(
            WorkspaceRepository workspaces,
            WorkspaceMembershipRepository memberships,
            UserAccountRepository users,
            UserProfileLookup userLookup,
            AuthenticatedUser current,
            WorkspaceAccess access,
            ImageProcessingService imageProcessing,
            MediaStorage mediaStorage,
            ActivityService activityService
    ) {
        this.workspaces = workspaces;
        this.memberships = memberships;
        this.users = users;
        this.userLookup = userLookup;
        this.current = current;
        this.access = access;
        this.imageProcessing = imageProcessing;
        this.mediaStorage = mediaStorage;
        this.activityService = activityService;
    }

    @Transactional
    public Workspace create(WorkspaceDtos.Create request) {
        UUID userId = current.id();
        Workspace workspace = workspaces.save(Workspace.create(request.name().trim(), userId));
        memberships.save(WorkspaceMembership.create(workspace.id(), userId, WorkspaceRole.OWNER));
        return workspace;
    }

    @Transactional(readOnly = true)
    public List<Workspace> list() {
        return workspaces.findAllByUserId(current.id());
    }

    @Transactional(readOnly = true)
    public Workspace get(UUID id) {
        return workspaces.findById(id).orElseThrow(() -> new NotFoundException("Workspace was not found"));
    }

    @Transactional(readOnly = true)
    public Workspace detail(UUID id) {
        access.member(id, current.id());
        return get(id);
    }

    @Transactional
    public Workspace update(UUID id, WorkspaceDtos.Update request) {
        access.require(id, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        Workspace workspace = get(id);
        workspace.rename(request.name().trim());
        return workspace;
    }

    @Transactional
    public Workspace updateBranding(UUID id, WorkspaceDtos.BrandingUpdate request) {
        access.require(id, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        Workspace workspace = get(id);
        String name = request.name().trim();
        String description = normalizeDescription(request.description());
        workspace.updateBranding(name, description);
        workspaces.saveAndFlush(workspace);

        activityService.record(
                id,
                current.id(),
                "workspace.branding_updated",
                "Updated workspace branding for \"" + name + "\"",
                null,
                null,
                "{\"name\":\"" + escapeJson(name) + "\"}"
        );
        return workspace;
    }

    @Transactional
    public Workspace uploadLogo(UUID id, MultipartFile file) {
        access.require(id, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        Workspace workspace = get(id);
        ImageProcessingService.ProcessedImage processed = imageProcessing.process(file);
        MediaAsset stored = mediaStorage.store(MediaPurpose.WORKSPACE_LOGO, id, current.id(), processed);
        workspace.updateLogoMediaId(stored.id());
        workspaces.saveAndFlush(workspace);
        mediaStorage.deleteAllForOwner(MediaPurpose.WORKSPACE_LOGO, id, stored.id());

        activityService.record(
                id,
                current.id(),
                "workspace.logo_updated",
                "Updated workspace logo",
                null,
                null,
                null
        );
        return workspace;
    }

    @Transactional
    public Workspace removeLogo(UUID id) {
        access.require(id, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);
        Workspace workspace = get(id);
        UUID previousLogoId = workspace.logoMediaId();
        workspace.clearLogo();
        workspaces.saveAndFlush(workspace);
        mediaStorage.deleteAllForOwner(MediaPurpose.WORKSPACE_LOGO, id, null);

        if (previousLogoId != null) {
            activityService.record(
                    id,
                    current.id(),
                    "workspace.logo_removed",
                    "Removed workspace logo",
                    null,
                    null,
                    null
            );
        }
        return workspace;
    }

    @Transactional(readOnly = true)
    public MediaAsset getLogo(UUID id) {
        access.member(id, current.id());
        Workspace workspace = get(id);
        if (workspace.logoMediaId() == null) {
            throw new NotFoundException("Workspace logo was not found");
        }
        return mediaStorage.findByIdAndPurpose(workspace.logoMediaId(), MediaPurpose.WORKSPACE_LOGO)
                .orElseThrow(() -> new NotFoundException("Workspace logo was not found"));
    }

    @Transactional(readOnly = true)
    public List<WorkspaceMembership> members(UUID id) {
        access.member(id, current.id());
        return memberships.findAllByWorkspaceId(id);
    }

    @Transactional(readOnly = true)
    public List<WorkspaceDtos.Member> memberViews(UUID id) {
        List<WorkspaceMembership> rows = members(id);
        Map<UUID, UserProfileLookup.UserSummary> summaries = userLookup.findSummaries(
                rows.stream().map(WorkspaceMembership::userId).toList()
        );
        return rows.stream()
                .map(m -> {
                    UserProfileLookup.UserSummary summary = summaries.get(m.userId());
                    if (summary == null) {
                        return WorkspaceDtos.Member.of(m);
                    }
                    return WorkspaceDtos.Member.of(m, summary.displayName(), summary.avatarUrl());
                })
                .toList();
    }

    @Transactional
    public WorkspaceMembership addOrChange(UUID id, WorkspaceDtos.MemberChange request) {
        access.require(id, current.id(), WorkspaceRole.OWNER);

        UUID targetUserId = request.userId();
        if (targetUserId == null && request.email() != null && !request.email().isBlank()) {
            String normalized = EmailNormalizer.normalize(request.email());
            UserAccount targetUser = users.findByEmailNormalized(normalized)
                    .orElseThrow(() -> new NotFoundException("User was not found"));
            targetUserId = targetUser.id();
        }

        if (targetUserId == null || !users.existsById(targetUserId)) {
            throw new NotFoundException("User was not found");
        }

        final UUID finalTargetUserId = targetUserId;
        WorkspaceMembership membership = memberships.findByWorkspaceIdAndUserId(id, finalTargetUserId)
                .orElseGet(() -> WorkspaceMembership.create(id, finalTargetUserId, request.role()));

        if (membership.role() == WorkspaceRole.OWNER
                && request.role() != WorkspaceRole.OWNER
                && memberships.countByWorkspaceIdAndRole(id, WorkspaceRole.OWNER) == 1) {
            throw new ConflictException("Cannot demote the last workspace owner");
        }

        membership.changeRole(request.role());
        return memberships.save(membership);
    }

    @Transactional
    public WorkspaceDtos.Member addOrChangeView(UUID id, WorkspaceDtos.MemberChange request) {
        WorkspaceMembership membership = addOrChange(id, request);
        UserProfileLookup.UserSummary summary = userLookup.findSummary(membership.userId(), null);
        return WorkspaceDtos.Member.of(membership, summary.displayName(), summary.avatarUrl());
    }

    @Transactional
    public void remove(UUID id, UUID userId) {
        access.require(id, current.id(), WorkspaceRole.OWNER);
        WorkspaceMembership membership = memberships.findByWorkspaceIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Member was not found in workspace"));

        if (membership.role() == WorkspaceRole.OWNER && memberships.countByWorkspaceIdAndRole(id, WorkspaceRole.OWNER) == 1) {
            throw new ConflictException("Cannot remove the last workspace owner");
        }

        memberships.delete(membership);
    }

    private static String normalizeDescription(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String escapeJson(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }
}
