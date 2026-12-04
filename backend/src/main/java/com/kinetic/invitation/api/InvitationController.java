package com.kinetic.invitation.api;

import com.kinetic.foundation.error.RateLimitExceededException;
import com.kinetic.invitation.service.InvitationRateLimiter;
import com.kinetic.invitation.service.InvitationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Validated
public class InvitationController {

    private final InvitationService invitationService;
    private final InvitationRateLimiter rateLimiter;

    public InvitationController(InvitationService invitationService, InvitationRateLimiter rateLimiter) {
        this.invitationService = invitationService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/api/v1/workspaces/{workspaceId}/invitations")
    public ResponseEntity<InvitationDtos.AdminView> create(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody InvitationDtos.Create request
    ) {
        InvitationDtos.AdminView created = invitationService.createInvitation(workspaceId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/api/v1/workspaces/{workspaceId}/invitations")
    public List<InvitationDtos.AdminView> list(@PathVariable UUID workspaceId) {
        return invitationService.listInvitations(workspaceId);
    }

    @DeleteMapping("/api/v1/workspaces/{workspaceId}/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(
            @PathVariable UUID workspaceId,
            @PathVariable UUID invitationId
    ) {
        invitationService.revokeInvitation(workspaceId, invitationId);
    }

    @PostMapping("/api/v1/workspaces/{workspaceId}/invitations/{invitationId}/resend")
    public InvitationDtos.AdminView resend(
            @PathVariable UUID workspaceId,
            @PathVariable UUID invitationId
    ) {
        return invitationService.resendInvitation(workspaceId, invitationId);
    }

    @PostMapping("/api/v1/invitations/lookup")
    public InvitationDtos.PublicView lookup(
            @Valid @RequestBody InvitationDtos.TokenRequest request,
            HttpServletRequest httpRequest
    ) {
        enforceRateLimit(httpRequest);
        return invitationService.getPublicInvitation(request.token());
    }

    @PostMapping("/api/v1/invitations/accept")
    public InvitationDtos.AcceptResponse accept(
            @Valid @RequestBody InvitationDtos.TokenRequest request,
            HttpServletRequest httpRequest
    ) {
        enforceRateLimit(httpRequest);
        return invitationService.acceptInvitation(request.token());
    }

    private void enforceRateLimit(HttpServletRequest httpRequest) {
        if (!rateLimiter.tryAcquire(httpRequest.getRemoteAddr())) {
            throw new RateLimitExceededException("Too many verification attempts. Please wait a moment and try again.");
        }
    }
}
