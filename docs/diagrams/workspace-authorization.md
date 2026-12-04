# Workspace Authorization & Multi-Tenancy Diagram

Every tenant-scoped operation resolves the target resource to its parent workspace and enforces membership and role checks in the service layer via `WorkspaceAccess` and `WorkspaceAuthorization`, returning `404` for outsiders to avoid resource enumeration.

```mermaid
flowchart TD
    Req["Authenticated Request (Principal -> User ID)"] --> Resolve["Resolve Resource Scope (Workspace / Project / Column / Task / Comment)"]
    Resolve --> CheckMember{"WorkspaceMembershipRepository.findByWorkspaceIdAndUserId"}

    CheckMember -->|"Not a Member"| Outsider["404 NOT_FOUND (Prevents Tenant Enumeration)"]
    CheckMember -->|"Active Member"| RoleCheck{"Check Required WorkspaceRole"}

    RoleCheck -->|"MEMBER+"| MemberOps["View Workspace, Fetch Logo & Shared Avatars, Read/Create Projects & Tasks, Move Tasks, Comment, Export Activity"]
    RoleCheck -->|"ADMIN+"| AdminOps["Update Workspace Branding & Logo, Update Projects, Create/Resend/Revoke Invitations, Moderate Comments"]
    RoleCheck -->|"OWNER Only"| OwnerOps["Direct Add/Change/Remove Members, Role Changes (Sole-Owner Safeguard Prevents Removing/Demoting Last OWNER)"]
```
