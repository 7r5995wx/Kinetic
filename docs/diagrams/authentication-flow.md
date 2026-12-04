# Authentication & CSRF Flow Diagram

Session-based authentication uses BCrypt strength 12, session fixation rotation (`migrateSession`), `HttpOnly` + `SameSite=Lax` cookies, and synchronizer-token CSRF protection (`X-CSRF-TOKEN`).

```mermaid
sequenceDiagram
    actor User as Browser Client
    participant Proxy as Next.js Proxy (/api/v1/*)
    participant Security as Spring Security + AuthController
    participant DB as PostgreSQL (users)

    Note over User,Security: 1. CSRF Bootstrap
    User->>Proxy: GET /api/v1/auth/csrf
    Proxy->>Security: GET /api/v1/auth/csrf
    Security-->>User: 200 OK {"headerName":"X-CSRF-TOKEN","token":"..."} + Set-Cookie XSRF-TOKEN

    Note over User,DB: 2. Registration or Login
    User->>Proxy: POST /api/v1/auth/register or /login (with X-CSRF-TOKEN)
    Proxy->>Security: Forward with X-CSRF-TOKEN + XSRF-TOKEN cookie
    Security->>DB: Verify / Insert email_normalized & BCrypt(12) hash
    DB-->>Security: UserAccount
    Security->>Security: Rotate session ID (migrateSession) & save SecurityContext
    Security-->>User: 200/201 UserResponse + Set-Cookie JSESSIONID (HttpOnly, SameSite=Lax, Secure)

    Note over User,DB: 3. Authenticated State & Mutations
    User->>Proxy: GET /api/v1/auth/me (cookie JSESSIONID)
    Proxy->>Security: Forward session cookie
    Security-->>User: 200 OK UserResponse (id, displayName, email, avatarUrl)

    User->>Proxy: PATCH/POST/DELETE /api/v1/... (JSESSIONID + X-CSRF-TOKEN)
    Proxy->>Security: Validate session + CSRF token
    Security-->>User: 200/201/204 Response (or 403/401 on invalid token/session)

    Note over User,Security: 4. Logout
    User->>Proxy: POST /api/v1/auth/logout (JSESSIONID + X-CSRF-TOKEN)
    Proxy->>Security: Invalidate HttpSession + expire JSESSIONID cookie
    Security-->>User: 204 No Content
```
