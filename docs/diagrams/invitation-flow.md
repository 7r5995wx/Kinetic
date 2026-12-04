# Workspace Invitation Flow Diagram

Workspace invitations issue 256-bit `SecureRandom` tokens whose SHA-256 hashes are persisted in `workspace_invitations` with optimistic locking (`@Version`) and a PostgreSQL unique partial index preventing duplicate pending invitations for the same email.

```mermaid
sequenceDiagram
    actor Admin as OWNER / ADMIN
    actor Invitee as Collaborator Browser
    participant Controller as InvitationController (+RateLimiter)
    participant Service as InvitationService & TokenService
    participant Email as InvitationEmailSender
    participant DB as PostgreSQL (workspace_invitations)

    Note over Admin,DB: 1. Invitation Dispatch
    Admin->>Controller: POST /api/v1/workspaces/{id}/invitations (email, ADMIN/MEMBER)
    Controller->>Service: Verify OWNER/ADMIN role & forbid OWNER invite role
    Service->>Service: Generate 32-byte SecureRandom token + compute SHA-256 token_hash
    Service->>DB: Insert PENDING invitation (expires in 7 days; unique pending index)
    Service->>Email: Send invitation URL (/invitations/{rawToken})
    Service->>DB: Record invitation.created in workspace_activities

    Note over Invitee,DB: 2. Public Rate-Limited Token Inspection
    Invitee->>Controller: POST /api/v1/invitations/lookup (JSON body {token})
    Controller->>Controller: Check bounded LRU rate limiter (10 req / 60s per remoteAddr)
    Controller->>Service: Hash token with SHA-256 & query token_hash
    Service-->>Invitee: PublicView (workspaceName, inviterName, masked email, status, expiresAt)

    Note over Invitee,DB: 3. Authenticated Email-Matched Acceptance
    Invitee->>Controller: POST /api/v1/invitations/accept (Authenticated session + JSON body {token})
    Controller->>Service: Verify PENDING & unexpired & user.email_normalized == invitation.email_normalized
    Service->>DB: Create WorkspaceMembership + mark invitation ACCEPTED + log invitation.accepted
    Service-->>Invitee: 200 OK {workspaceId, role}
```
