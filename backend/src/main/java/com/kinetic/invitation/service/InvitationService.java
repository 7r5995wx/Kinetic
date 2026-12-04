package com.kinetic.invitation.service;

import com.kinetic.activity.service.ActivityService;
import com.kinetic.foundation.error.ConflictException;
import com.kinetic.foundation.error.NotFoundException;
import com.kinetic.foundation.security.AuthenticatedUser;
import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.identity.service.EmailNormalizer;
import com.kinetic.identity.service.UserProfileLookup;
import com.kinetic.invitation.api.InvitationDtos;
import com.kinetic.invitation.domain.InvitationStatus;
import com.kinetic.invitation.domain.WorkspaceInvitation;
import com.kinetic.invitation.email.InvitationEmailSender;
import com.kinetic.invitation.repository.WorkspaceInvitationRepository;
import com.kinetic.media.api.MediaUrls;
import com.kinetic.workspace.domain.Workspace;
import com.kinetic.workspace.domain.WorkspaceMembership;
import com.kinetic.workspace.repository.WorkspaceMembershipRepository;
import com.kinetic.workspace.repository.WorkspaceRepository;
import com.kinetic.workspace.security.WorkspaceRole;
import com.kinetic.workspace.service.WorkspaceAccess;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InvitationService {

    private static final int DEFAULT_EXPIRATION_DAYS = 7;

    private final WorkspaceInvitationRepository invitations;
    private final WorkspaceRepository workspaces;
    private final WorkspaceMembershipRepository memberships;
    private final UserAccountRepository users;
    private final UserProfileLookup userLookup;
    private final WorkspaceAccess access;
    private final AuthenticatedUser current;
    private final InvitationTokenService tokenService;
    private final InvitationEmailSender emailSender;
    private final ActivityService activityService;

    public InvitationService(
            WorkspaceInvitationRepository invitations,
            WorkspaceRepository workspaces,
            WorkspaceMembershipRepository memberships,
            UserAccountRepository users,
            UserProfileLookup userLookup,
            WorkspaceAccess access,
            AuthenticatedUser current,
            InvitationTokenService tokenService,
            InvitationEmailSender emailSender,
            ActivityService activityService
    ) {
        this.invitations = invitations;
        this.workspaces = workspaces;
        this.memberships = memberships;
        this.users = users;
        this.userLookup = userLookup;
        this.access = access;
        this.current = current;
        this.tokenService = tokenService;
        this.emailSender = emailSender;
        this.activityService = activityService;
    }

    @Transactional
    public InvitationDtos.AdminView createInvitation(UUID workspaceId, InvitationDtos.Create request) {
        access.require(workspaceId, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);

        if (request.role() == WorkspaceRole.OWNER) {
            throw new ConflictException("ROLE_NOT_PERMITTED", "Cannot invite a member as OWNER. Ownership must be transferred directly.");
        }

        String normalized = EmailNormalizer.normalize(request.email());

        // Check if user is already a member
        users.findByEmailNormalized(normalized).ifPresent(user -> {
            if (memberships.findByWorkspaceIdAndUserId(workspaceId, user.id()).isPresent()) {
                throw new ConflictException("User is already a member of this workspace");
            }
        });

        // Check for existing pending invitation
        Optional<WorkspaceInvitation> existingOpt = invitations.findByWorkspaceIdAndEmailNormalizedAndStatus(
                workspaceId, normalized, InvitationStatus.PENDING
        );
        if (existingOpt.isPresent()) {
            WorkspaceInvitation existing = existingOpt.get();
            if (existing.isPending()) {
                throw new ConflictException("A pending invitation already exists for this email address");
            }
            // Persist EXPIRED transition before inserting a new PENDING invitation under the unique partial index
            existing.markExpired();
            invitations.saveAndFlush(existing);
        }

        String rawToken = tokenService.generateRawToken();
        String tokenHash = tokenService.hashToken(rawToken);
        Instant expiresAt = Instant.now().plus(DEFAULT_EXPIRATION_DAYS, ChronoUnit.DAYS);

        WorkspaceInvitation invitation = WorkspaceInvitation.create(
                workspaceId,
                request.email().trim(),
                normalized,
                request.role(),
                tokenHash,
                current.id(),
                expiresAt
        );

        WorkspaceInvitation saved = saveWithPendingConflictGuard(invitation);

        Workspace workspace = workspaces.findById(workspaceId)
                .orElseThrow(() -> new NotFoundException("Workspace was not found"));
        UserAccount inviter = users.findById(current.id())
                .orElseThrow(() -> new NotFoundException("Inviter user was not found"));

        // Delivery must execute inside transaction; if it throws, transaction rolls back
        emailSender.sendInvitation(saved.email(), workspace.name(), inviter.displayName(), rawToken, expiresAt);

        activityService.record(
                workspaceId,
                current.id(),
                "invitation.created",
                "Invited " + saved.email() + " as " + saved.role(),
                null,
                null,
                "{\"email\":\"" + escapeJson(saved.email()) + "\",\"role\":\"" + saved.role() + "\"}"
        );

        return InvitationDtos.AdminView.of(saved, inviter.displayName(), MediaUrls.avatarUrl(inviter.avatarMediaId()));
    }

    @Transactional(readOnly = true)
    public List<InvitationDtos.AdminView> listInvitations(UUID workspaceId) {
        access.require(workspaceId, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);

        List<WorkspaceInvitation> list = invitations.findAllByWorkspaceIdOrderByCreatedAtDesc(workspaceId);
        Map<UUID, UserProfileLookup.UserSummary> inviters = userLookup.findSummaries(
                list.stream().map(WorkspaceInvitation::invitedBy).toList()
        );

        return list.stream()
                .map(inv -> {
                    UserProfileLookup.UserSummary inviter = inviters.get(inv.invitedBy());
                    return InvitationDtos.AdminView.of(
                            inv,
                            inviter != null ? inviter.displayName() : "Former Member",
                            inviter != null ? inviter.avatarUrl() : null
                    );
                })
                .toList();
    }

    @Transactional
    public void revokeInvitation(UUID workspaceId, UUID invitationId) {
        access.require(workspaceId, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);

        WorkspaceInvitation invitation = invitations.findByIdAndWorkspaceId(invitationId, workspaceId)
                .orElseThrow(() -> new NotFoundException("Invitation was not found"));

        if (!invitation.isPending()) {
            throw new ConflictException("Only pending invitations can be revoked");
        }

        invitation.revoke(current.id());
        invitations.saveAndFlush(invitation);

        activityService.record(
                workspaceId,
                current.id(),
                "invitation.revoked",
                "Revoked invitation for " + invitation.email(),
                null,
                null,
                "{\"email\":\"" + escapeJson(invitation.email()) + "\"}"
        );
    }

    @Transactional
    public InvitationDtos.AdminView resendInvitation(UUID workspaceId, UUID invitationId) {
        access.require(workspaceId, current.id(), WorkspaceRole.OWNER, WorkspaceRole.ADMIN);

        WorkspaceInvitation invitation = invitations.findByIdAndWorkspaceId(invitationId, workspaceId)
                .orElseThrow(() -> new NotFoundException("Invitation was not found"));

        if (invitation.status() == InvitationStatus.ACCEPTED) {
            throw new ConflictException("Accepted invitations cannot be resent");
        }
        if (invitation.status() == InvitationStatus.REVOKED) {
            throw new ConflictException("Revoked invitations cannot be resent");
        }

        // Prevent resending if the target user has already become a workspace member
        users.findByEmailNormalized(invitation.emailNormalized()).ifPresent(user -> {
            if (memberships.findByWorkspaceIdAndUserId(workspaceId, user.id()).isPresent()) {
                throw new ConflictException("User is already a member of this workspace");
            }
        });

        // Prevent creating a duplicate pending invitation for the same email
        invitations.findByWorkspaceIdAndEmailNormalizedAndStatus(
                workspaceId, invitation.emailNormalized(), InvitationStatus.PENDING
        ).ifPresent(other -> {
            if (!other.id().equals(invitation.id())) {
                if (other.isPending()) {
                    throw new ConflictException("A pending invitation already exists for this email address");
                }
                other.markExpired();
                invitations.saveAndFlush(other);
            }
        });

        String rawToken = tokenService.generateRawToken();
        String tokenHash = tokenService.hashToken(rawToken);
        Instant expiresAt = Instant.now().plus(DEFAULT_EXPIRATION_DAYS, ChronoUnit.DAYS);

        invitation.refresh(tokenHash, expiresAt);
        WorkspaceInvitation saved = saveWithPendingConflictGuard(invitation);

        Workspace workspace = workspaces.findById(workspaceId)
                .orElseThrow(() -> new NotFoundException("Workspace was not found"));
        UserAccount inviter = users.findById(current.id())
                .orElseThrow(() -> new NotFoundException("Inviter user was not found"));

        emailSender.sendInvitation(saved.email(), workspace.name(), inviter.displayName(), rawToken, expiresAt);

        activityService.record(
                workspaceId,
                current.id(),
                "invitation.resent",
                "Resent invitation to " + saved.email(),
                null,
                null,
                "{\"email\":\"" + escapeJson(saved.email()) + "\",\"role\":\"" + saved.role() + "\"}"
        );

        return InvitationDtos.AdminView.of(saved, inviter.displayName(), MediaUrls.avatarUrl(inviter.avatarMediaId()));
    }

    @Transactional(readOnly = true)
    public InvitationDtos.PublicView getPublicInvitation(String rawToken) {
        String tokenHash = tokenService.hashToken(rawToken);
        WorkspaceInvitation invitation = invitations.findByTokenHash(tokenHash)
                .orElseThrow(() -> new NotFoundException("Invitation was not found or link is invalid"));

        Workspace workspace = workspaces.findById(invitation.workspaceId())
                .orElseThrow(() -> new NotFoundException("Workspace was not found"));

        String inviterName = users.findById(invitation.invitedBy())
                .map(UserAccount::displayName)
                .orElse("Workspace Admin");

        return InvitationDtos.PublicView.of(invitation, workspace.name(), inviterName);
    }

    @Transactional
    public InvitationDtos.AcceptResponse acceptInvitation(String rawToken) {
        String tokenHash = tokenService.hashToken(rawToken);
        WorkspaceInvitation invitation = invitations.findByTokenHash(tokenHash)
                .orElseThrow(() -> new NotFoundException("Invitation was not found or link is invalid"));

        if (invitation.status() == InvitationStatus.ACCEPTED) {
            throw new ConflictException("Invitation has already been accepted");
        }
        if (invitation.status() == InvitationStatus.REVOKED) {
            throw new ConflictException("Invitation has been revoked");
        }
        if (invitation.isExpired()) {
            throw new ConflictException("Invitation has expired");
        }

        UUID currentUserId = current.id();
        UserAccount currentUser = users.findById(currentUserId)
                .orElseThrow(() -> new NotFoundException("User was not found"));

        if (!invitation.emailNormalized().equalsIgnoreCase(currentUser.emailNormalized())) {
            throw new AccessDeniedException("This invitation was issued to " + invitation.email() + ". Please log in with the invited email address.");
        }

        // Add to workspace membership if not already a member
        Optional<WorkspaceMembership> existingMembership = memberships.findByWorkspaceIdAndUserId(
                invitation.workspaceId(), currentUserId
        );
        if (existingMembership.isEmpty()) {
            WorkspaceMembership membership = WorkspaceMembership.create(
                    invitation.workspaceId(), currentUserId, invitation.role()
            );
            try {
                memberships.saveAndFlush(membership);
            } catch (DataIntegrityViolationException ex) {
                throw new ConflictException("Invitation has already been accepted");
            }
        }

        invitation.accept(currentUserId);
        invitations.saveAndFlush(invitation);

        activityService.record(
                invitation.workspaceId(),
                currentUserId,
                "invitation.accepted",
                currentUser.displayName() + " joined the workspace via invitation",
                null,
                null,
                "{\"email\":\"" + escapeJson(currentUser.email()) + "\",\"role\":\"" + invitation.role() + "\"}"
        );

        return new InvitationDtos.AcceptResponse(invitation.workspaceId(), invitation.role());
    }

    private WorkspaceInvitation saveWithPendingConflictGuard(WorkspaceInvitation invitation) {
        try {
            return invitations.saveAndFlush(invitation);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("A pending invitation already exists for this email address");
        }
    }

    private String escapeJson(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }
}
