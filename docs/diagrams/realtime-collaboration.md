# Real-Time Collaboration & Resynchronization Diagram

Vercel serverless edge routing does not hold long-lived WebSocket connections, so browsers acquire a 60-second single-use ticket via the same-origin REST proxy and connect directly to Render over WSS/STOMP. WebSocket messages serve strictly as post-commit invalidation hints; REST remains the authoritative source of truth.

```mermaid
sequenceDiagram
    actor ClientA as Collaborator A (Browser)
    actor ClientB as Collaborator B (Browser)
    participant Proxy as Vercel Proxy (/api/v1/*)
    participant API as Render Spring Boot REST
    participant WS as Render STOMP Broker & Interceptor
    participant DB as PostgreSQL 17

    Note over ClientB,WS: 1. Single-Use WebSocket Authentication & Subscription
    ClientB->>Proxy: POST /api/v1/auth/ws-ticket (Session Cookie + CSRF)
    Proxy->>API: Create 256-bit SecureRandom Ticket (60s TTL)
    API-->>ClientB: {"ticket":"...", "expiresInSeconds":60}
    ClientB->>WS: WSS CONNECT /ws (STOMP ticket header)
    WS->>WS: Redeem & delete ticket atomically (no replay)
    ClientB->>WS: SUBSCRIBE /topic/projects/{projectId}
    WS->>DB: WorkspaceAccess.require(project.workspaceId, userId, OWNER/ADMIN/MEMBER)
    WS-->>ClientB: Subscribed (Outsiders denied AccessDeniedException)

    Note over ClientA,ClientB: 2. Transactional Mutation & Post-Commit Broadcast
    ClientA->>Proxy: POST /api/v1/tasks/{id}/move (version=N)
    Proxy->>API: Validate membership + move task + check @Version
    API->>DB: Commit task position, version=N+1, and workspace_activities row
    DB-->>API: Transaction Committed
    API-)WS: @TransactionalEventListener(AFTER_COMMIT) emits task.moved hint
    WS-)ClientB: Compact hint {eventId, type:"task.moved", resourceId, version:N+1}

    Note over ClientB,DB: 3. Authoritative Resync & Reconnect Recovery
    ClientB->>Proxy: GET /api/v1/projects/{projectId}/tasks (Authoritative Snapshot)
    Proxy->>API: Query DB
    API-->>ClientB: Updated Tasks & Versions
```
