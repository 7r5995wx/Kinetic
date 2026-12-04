# Kinetic Engineering & Interview Preparation Guide

This document prepares you to explain Kinetic's architecture, engineering trade-offs, security controls, and implementation details in Senior/Mid/Entry-level SDE technical interviews. Every claim below reflects the actual codebase and configuration.

---

## A. Project Explanation

### 30-Second Introduction
> "Kinetic is a multi-tenant collaborative project management platform built as a deployable modular monolith using Java 21, Spring Boot 4.1.1, Next.js 14, and PostgreSQL 17. Users create isolated workspaces with role-based access (`OWNER`, `ADMIN`, `MEMBER`), collaborate on real-time STOMP Kanban boards guarded by optimistic locking (`@Version`), audit changes via transactional activity streams and CSV/JSON exports, invite teammates using SHA-256 hashed tokens, and customize profiles and workspace branding with magic-byte validated image uploads."

### 2-Minute Project Walkthrough
1. **Architecture & Multi-Tenancy**: Kinetic separates domain boundaries inside one modular monolith (`identity`, `workspace`, `media`, `project`, `task`, `comment`, `activity`, `invitation`, `realtime`, `foundation`). Every tenant resource belongs to a `Workspace`, and service-layer guards (`WorkspaceAccess`) resolve parent ownership chains before reading or mutating data.
2. **Authentication & Cross-Origin Boundary**: Instead of storing JWTs in `localStorage`, Kinetic uses server-managed `HttpSession` cookies (`HttpOnly`, `SameSite=Lax`, `Secure` in prod) plus synchronizer `X-CSRF-TOKEN` headers. In production on Vercel, Next.js proxies `/api/v1/*` to Render so cookies remain same-origin and immune to third-party cookie blocking.
3. **Kanban Ordering & Optimistic Concurrency**: Task positions are stored as contiguous integers (`0, 1, 2, ...`) rebalanced atomically inside a transaction. Every task edit/move/delete submits its `version`; conflicting concurrent updates fail cleanly with `409 Conflict`, letting the UI prompt the collaborator to reload authoritative state.
4. **Real-Time Collaboration**: Because Vercel serverless functions cannot hold long-lived WebSocket connections, the browser requests a short-lived (60s), single-use 256-bit ticket via REST (`POST /api/v1/auth/ws-ticket`), opens a direct WSS connection to Render, and passes the ticket in the STOMP `CONNECT` frame. Domain mutations emit compact invalidation hints via `@TransactionalEventListener(AFTER_COMMIT)`, and reconnects trigger REST resynchronization.
5. **Security & Hardening Features**: Includes `SafeMarkdown` XSS protection, CSV formula-injection neutralization (`'`), hashed single-use workspace invitations with a bounded LRU rate limiter, and strict image processing (`2 MB` cap, magic-byte sniffing, pre-decode decompression-bomb bounds, and buffer redrawing to strip EXIF/ancillary metadata).

---

## B. Architecture & Technology Rationale

| Choice | Why it fits Kinetic |
| :--- | :--- |
| **Spring Boot 4.1.1 / Java 21** | Strong type safety, declarative `@Transactional` ACID guarantees across entity + activity writes, Spring Security filter chain + STOMP `ChannelInterceptor`, and clean bean validation. |
| **PostgreSQL 17** | Relational foreign keys, partial unique indexes (`V6`), `TIMESTAMPTZ` UTC timestamps, strict check constraints, and `BYTEA` support via Flyway migrations. |
| **Next.js 14 App Router + TypeScript** | Strict TypeScript contracts (`src/types/api.ts`), built-in same-origin `/api/v1/:path*` proxy rewrite (`next.config.mjs`), and fast static/dynamic route splitting on Vercel. |
| **Session Auth + CSRF vs JWT** | Immediate session revocation on logout, zero token leakage into `localStorage`/JS memory, automatic session ID rotation (`migrateSession`) on auth transitions, paired with `CookieCsrfTokenRepository` (`X-CSRF-TOKEN`). |
| **WebSocket / STOMP + Tickets** | Built-in Spring topic routing (`/topic/workspaces/{id}`, `/topic/projects/{id}`), subscription authorization per destination, and decoupled REST proxy + direct WSS authentication without relying on cross-site cookies during upgrade. |
| **Optimistic Locking (`@Version`)** | Prevents silent lost updates on concurrent task edits/moves without holding database row locks open across user think-time. |
| **Flyway + `ddl-auto: validate`** | Schema evolution is deterministic (`V1`–`V5`, `V7` portable migrations + `V6` PostgreSQL vendor partial index), verified at boot before traffic is served, preventing Hibernate drift. |
| **Multi-Tenancy Model** | Shared-schema logical multi-tenancy keyed by `workspace_id` with service-layer `WorkspaceAccess.member()` / `require()` checks returning `404 NOT_FOUND` to non-members to prevent tenant enumeration. |

---

## C. Engineering Decisions

1. **Invitation Token Security (`InvitationService`, `InvitationTokenService`, `V6`)**
   - Generates 32-byte (`256-bit`) tokens via `SecureRandom`; persists **only** the SHA-256 hex digest (`token_hash`) in `workspace_invitations`.
   - Lookup (`POST /api/v1/invitations/lookup`) and redemption (`POST /api/v1/invitations/accept`) accept tokens in JSON POST bodies rather than URL paths so plaintext secrets stay out of proxy/HTTP access logs and Referer headers.
   - `V6` adds a PostgreSQL partial unique index on `(workspace_id, email_normalized) WHERE status = 'PENDING'` to prevent duplicate pending invitations under race conditions.
   - `InvitationRateLimiter` uses a synchronized bounded `LinkedHashMap` (access-order LRU capped at `10,000` keys) enforcing `10 requests / 60 seconds` per `HttpServletRequest.getRemoteAddr()`.

2. **CSV Formula Injection Prevention (`ActivityService.escapeCsvCell`)**
   - Neutralizes cells whose first character (or first non-whitespace/non-control character) is `=`, `+`, `-`, `@`, `\t`, or `\r` by prepending `'`, then applying RFC 4180 double-quote escaping.

3. **Image Upload Security (`ImageProcessingService`, `PostgresMediaStorage`)**
   - Rejects files over `2 MB` (`413 PAYLOAD_TOO_LARGE`).
   - Ignores filenames and browser `Content-Type` headers; inspects binary magic headers for JPEG (`FF D8 FF`), PNG (`89 50 4E 47 0D 0A 1A 0A`), or WebP (`RIFF...WEBP`).
   - Uses `ImageReader` with `ignoreMetadata = true` and inspects `getWidth(0)`/`getHeight(0)` against `<= 4096px` and `<= 12,000,000` pixels **before** decoding pixel buffers (preventing heap exhaustion from crafted headers / decompression bombs).
   - Scales proportionally to `<= 512px` and draws onto a fresh `BufferedImage` before re-encoding (stripping EXIF/PNG `tEXt` payloads and converting WebP -> PNG).
   - Updates `users.avatar_media_id` / `workspaces.logo_media_id` and flushes before deleting previous `media_assets` rows to preserve FK integrity with zero orphans.

4. **Authorization & Privacy Controls**
   - Non-members attempting to read or mutate workspaces, projects, columns, tasks, activities, or workspace logos receive `404 NOT_FOUND`.
   - `/api/v1/media/avatars/{mediaId}` allows access only to the owner or users who share at least one workspace (`existsSharedWorkspace`).
   - Public invitation inspection (`PublicView`) omits `inviterAvatarUrl` so unauthenticated landing pages never fire unauthorized `<img>` fetches.
   - Open-redirect protection (`getSafeRedirectPath`) rejects external hosts, `//`, `/\`, backslashes, and control characters on login/register redirects.

5. **Error Handling & Observability**
   - `RequestIdFilter` binds a trace `requestId`; `GlobalExceptionHandler` emits a consistent `ApiError` JSON envelope (`timestamp`, `status`, `code`, `message`, `fieldErrors`, `requestId`) while keeping stack traces strictly in server logs.

---

## D. Architectural Trade-Offs

| Decision | Trade-Off & Justification |
| :--- | :--- |
| **Modular Monolith vs. Microservices** | Keeps ACID transactions intact (e.g., task move + activity log commit atomically), avoids distributed consensus/RPC latency, and lowers portfolio hosting cost to one Render container while preserving strict package boundaries for future extraction. |
| **In-Memory Broker vs. Redis** | Spring's `SimpleBroker` and `ConcurrentHashMap` ticket/rate-limit stores eliminate another managed infrastructure dependency on a single Render instance, at the cost of no multi-replica fan-out (Phase 6 / Redis upgrade path is documented cleanly). |
| **PostgreSQL `BYTEA` vs. S3 Object Storage** | `MediaStorage` (`PostgresMediaStorage`) avoids S3 IAM credentials, signed URL drift, and cross-origin storage buckets for <= 512px sanitized avatars/logos, while allowing drop-in replacement by an S3 implementation later without touching controllers/services. |
| **Session Auth + Rewrite Proxy vs. JWT** | Eliminates XSS token theft from `localStorage` and gives instant server-side logout/session invalidation; relies on Next.js `/api/v1/*` rewrite proxy in cross-domain hosting to keep cookies `SameSite=Lax`. |
| **Optimistic Locking vs. Pessimistic Locking** | Improves throughput and eliminates user-held database row locks; requires clients to handle `409 Conflict` by reloading state before retrying. |

---

## E. Current Limitations

1. **Email Provider Placeholder**: `InvitationEmailSender` currently binds `LoggingInvitationEmailSender`, logging redacted dispatch telemetry (`to=bo***@domain`, `[REDACTED]` token) rather than sending SMTP/API emails. Production email delivery requires implementing `InvitationEmailSender` (e.g., Resend/SES) paired with a transactional outbox so external HTTP calls do not hold DB connections open.
2. **In-Memory Rate Limiter & WebSocket Registry**: `InvitationRateLimiter` (`10,000` IP cap) and `WebSocketTicketService` + STOMP `SimpleBroker` are process-local. Multi-instance horizontal scaling requires Redis.
3. **Render Free-Tier Cold Starts & Neon Limits**: Render Free services spin down after 15 minutes of inactivity (~50–60s cold start), disconnecting active WebSockets. `StompClient` counters this via bounded exponential backoff with jitter and REST resynchronization upon reconnect; HikariCP is tuned conservatively (`max-pool-size: 5`, `minimum-idle: 1`).

---

## F. 30+ Technical Interview Questions & Project-Specific Answers

### Architecture & System Design
1. **Why did you build Kinetic as a modular monolith instead of microservices?**
   Because Kinetic's core invariants require ACID transactions across features—for example, updating a task position, incrementing its `@Version`, and inserting an immutable `WorkspaceActivity` row in one commit. A modular monolith keeps domain boundaries cleanly separated (`identity`, `workspace`, `media`, `project`, `task`, `comment`, `activity`, `invitation`, `realtime`) inside one process without network serialization or distributed saga complexity.
2. **How do domain modules communicate without coupling to each other's internals?**
   Modules interact via injected Spring service beans (`WorkspaceAccess`, `ProjectService`, `ActivityService`, `UserProfileLookup`) and domain events (`RealtimeEventPublisher`), rather than ad-hoc cross-module SQL or shared mutable entities.
3. **Why does Next.js proxy `/api/v1/*` to Render instead of calling Render directly from the browser?**
   Modern browsers restrict cross-site third-party cookies (`SameSite=None` blocks in Safari ITP/Firefox ETP). By rewriting `/api/v1/:path*` inside `frontend/next.config.mjs`, browser REST requests become same-origin to Vercel, enabling strict `HttpOnly; Secure; SameSite=Lax` cookies.
4. **If REST calls use the same-origin proxy, why do WebSockets connect directly to Render?**
   Vercel Serverless Functions cannot maintain persistent duplex WebSocket connections. Therefore, browsers connect directly to `wss://kinetic-backend-1mxe.onrender.com/ws`.
5. **How do WebSockets authenticate without cross-site cookies?**
   The client calls `POST /api/v1/auth/ws-ticket` over the authenticated same-origin REST proxy to obtain a 256-bit `SecureRandom` ticket with a 60-second TTL, then passes it in the STOMP `CONNECT` `ticket` header. `RealtimeChannelInterceptor` redeems and deletes it atomically via `ConcurrentHashMap.remove()`.

### Authentication, Sessions & Security
6. **How do you prevent session fixation during login or registration?**
   `SecurityConfiguration` configures `SessionManagementConfigurer.sessionFixation().migrateSession()` and injects `ChangeSessionIdAuthenticationStrategy`, rotating the `JSESSIONID` upon authentication.
7. **How is CSRF protection configured for an SPA frontend?**
   Spring Security uses `CookieCsrfTokenRepository.withHttpOnlyFalse()` expecting header `X-CSRF-TOKEN`. The frontend calls `GET /api/v1/auth/csrf` to cache the token, attaches `X-CSRF-TOKEN` on all unsafe methods (`POST`, `PATCH`, `PUT`, `DELETE`) including `FormData` uploads, and clears the cache on logout.
8. **Why does Kinetic return `404` instead of `403` when a non-member requests another workspace?**
   Returning `403` confirms the UUID exists (tenant enumeration). `WorkspaceAccess.member()` throws `NotFoundException` (`404`) if the user has no membership row, while `WorkspaceAccess.require()` throws `AccessDeniedException` (`403`) only when an authenticated member lacks the required role (`OWNER` or `ADMIN`).
9. **How do you prevent IDOR across nested project/column/task endpoints?**
   Services verify the full parent-child chain: e.g., `TaskService` resolves the task -> project -> workspace, calls `WorkspaceAccess.member`/`require` on that workspace, verifies `column.projectId == task.projectId`, and verifies any `assigneeId` is actually a member of that workspace (`validateAssignee`).
10. **How does `SafeMarkdown` stop XSS payloads in comments?**
    It never uses `dangerouslySetInnerHTML`. Inline links validate protocols via `isSafeUrl()`, permitting only `http://`, `https://`, or `#` fragments and neutralizing `javascript:`/`data:`/`vbscript:` schemes into inert text spans while relying on React's default DOM text escaping for all raw content.
11. **How does open-redirect validation work after login and registration?**
    `getSafeRedirectPath` requires the target to start with a single `/` (blocking `//`, `/\`, `http://`, `https://`), rejects control characters and backslashes, parses against a dummy origin verifying same-origin, and blocks redirect loops to `/login` or `/register`.
12. **How did you fix CSV formula injection, and why check leading whitespace?**
    Spreadsheet applications like Excel/Calc execute formulas if cells start with `=`, `+`, `-`, `@`, `\t`, or `\r`—including cases preceded by leading spaces or control characters (e.g., `"  =CMD(...)"`). `ActivityService.escapeCsvCell` scans past leading whitespace/control characters, triggers on direct or leading formula characters, prepends `'`, and RFC-4180 quotes the output.

### Real-Time & Concurrency
13. **Why emit WebSocket events with `@TransactionalEventListener(phase = AFTER_COMMIT)`?**
    If a domain transaction rolls back (e.g., optimistic lock conflict or validation failure), emitting inside the service method would broadcast phantom updates to peers. `AFTER_COMMIT` ensures notifications fire only after durable PostgreSQL commit.
14. **How does the frontend prevent stale UI state if a WebSocket event is missed or Render sleeps?**
    WebSocket payloads carry compact metadata (`eventId`, `type`, `resourceId`, `version`). `StompClient` uses exponential backoff with jitter on disconnect, fetches a fresh `ws-ticket` before reconnecting, and triggers REST resynchronization (`onReconnectSync`) to pull authoritative state.
15. **How can you guarantee STOMP clients cannot forge workspace broadcasts or spy on other rooms?**
    `RealtimeChannelInterceptor` intercepts every `SUBSCRIBE` frame against regexes `/topic/workspaces/{uuid}` and `/topic/projects/{uuid}`, verifies active workspace membership for the authenticated `KineticUserPrincipal`, rejects unknown destinations, and blocks any client `SEND` frame targeting `/topic/**`.
16. **How does optimistic locking work on tasks?**
    `Task` has a JPA `@Version` column (`version`). Mutations compare the submitted `version` against the current DB state (and task move/delete verify version explicitly, throwing `ConflictException` -> `409`), returning a clear conflict alert in the board/task UI with a one-click reload action.
17. **How is dense contiguous column ordering maintained?**
    Moving a task rebalances integer `position` values (`0, 1, 2, ...`) inside a single transaction across the source and destination columns, updating the task version atomically.
18. **How does Kinetic prevent losing the last workspace `OWNER`?**
    In `WorkspaceService.addOrChange` and `remove`, attempting to demote or remove an `OWNER` checks `memberships.countByWorkspaceIdAndRole(id, WorkspaceRole.OWNER) == 1` and rejects with `409 Conflict` (`Sole Owner Safeguard`). Concurrent transactions are protected by database constraints/transaction isolation.

### Database & Migrations
19. **Why split `V6` into `db/vendor/postgresql` while `V1`–`V5` and `V7` live in `db/migration`?**
    Local tests default to embedded H2 (`PostgreSQL` compatibility mode) for fast offline execution, while H2 does not support PostgreSQL's `CREATE UNIQUE INDEX ... WHERE status = 'PENDING'` syntax. Putting `V6` in `classpath:db/vendor/{vendor}` runs partial unique indexes automatically on PostgreSQL (Neon + GitHub Actions `postgres:17-alpine`) while keeping H2 tests green.
20. **Why is `hibernate.ddl-auto` set to `validate`?**
    Schema changes must go through reviewed, repeatable Flyway SQL migrations rather than Hibernate auto-altering production tables. Startup fails immediately if entities and database schema diverge.
21. **Why avoid `@Lob` on `MediaAsset.content` (`byte[]`)?**
    In PostgreSQL with Hibernate, `@Lob` on `byte[]` often maps to Large Object OIDs (`bigint`) rather than inline `BYTEA` columns, breaking `ddl-auto: validate` against `BYTEA` and risking leaked OID blobs on delete. Mapping `byte[]` directly to `BYTEA` works identically in H2 and PostgreSQL.
22. **How do you prevent N+1 queries when enriching comments, activities, members, and invitations with avatars?**
    `UserProfileLookup.findSummaries()` extracts the distinct `Set<UUID>` of user IDs on the current page/list and loads all `UserAccount` records in a single `findAllById` SQL query before mapping DTOs.

### Invitations & Media Pipeline
23. **How do you prevent duplicate pending invitations under concurrent requests?**
    Both an explicit application check (`findByWorkspaceIdAndEmailNormalizedAndStatus`) and PostgreSQL's `V6` unique partial index on `(workspace_id, email_normalized) WHERE status = 'PENDING'` enforce uniqueness at the database level; `DataIntegrityViolationException` maps to `409 Conflict`.
24. **Why store invitation tokens as SHA-256 hashes rather than BCrypt?**
    Invitation tokens are high-entropy (`256-bit`) random secrets rather than low-entropy human passwords, so fast SHA-256 hashing enables indexed `O(1)` lookup by `token_hash` with negligible preimage/brute-force risk and zero timing leakage in logs.
25. **Why did you add `com.twelvemonkeys.imageio:imageio-webp`?**
    JDK 21 `ImageIO` natively reads JPEG and PNG, not WebP. Adding TwelveMonkeys `imageio-webp` allows safe server-side decoding of WebP uploads before re-encoding them as normalized PNGs without native JNI binaries.
26. **How do you prevent decompression bombs (pixel-flood attacks) in uploaded images?**
    Before calling `reader.read(0)`, `ImageProcessingService` queries the image header via `reader.getWidth(0)` and `reader.getHeight(0)` and enforces `<= 4096` pixels per axis and `<= 12,000,000` total pixels. Oversized headers fail before the JVM allocates a multi-hundred-megabyte `BufferedImage`.
27. **How do you strip malicious EXIF/tEXt metadata or polyglot payloads from avatars and logos?**
    We pass `ignoreMetadata = true` to `ImageReader`, draw the decoded pixels onto a brand-new `BufferedImage` (`TYPE_INT_RGB` or `TYPE_INT_ARGB`), and re-encode with `ImageIO` (`ImageProcessingServiceTest` asserts injected PNG `tEXt` scripts are stripped).
28. **How do you prevent orphaned `media_assets` rows when a user replaces or deletes an avatar/logo?**
    `ProfileService` and `WorkspaceService` first assign the new `mediaId` (or `null`), call `saveAndFlush()` on the owning `UserAccount`/`Workspace` so the old foreign key is released, and then invoke `PostgresMediaStorage.deleteAllForOwner()` to purge superseded rows.

### Testing, CI/CD & Production Operations
29. **What happens in CI that local H2 tests don't cover?**
    Local `./mvnw test` uses H2 in PostgreSQL mode for zero-Docker speed. GitHub Actions (`Backend CI`) spins up a real `postgres:17-alpine` container, executing all Flyway migrations (`V1`–`V7`, including vendor `V6`) and all 114 tests against genuine PostgreSQL.
30. **Why is HikariCP configured with `maximum-pool-size: 5` in production (`application-prod.yml`)?**
    Neon Serverless Free imposes modest concurrent connection limits, and Render Free runs on 0.1 CPU / 512 MB RAM. A small bounded pool prevents connection exhaustion while serving stateless REST handlers quickly (`spring.jpa.open-in-view: false` keeps DB connections from being held across JSON serialization/view rendering).
31. **Why must multipart `FormData` uploads omit the `Content-Type` header in `apiClient`?**
    Setting `Content-Type: application/json` or even manual `multipart/form-data` breaks the auto-generated `boundary=...` parameter that `fetch` computes for `FormData`. Omitting `Content-Type` lets the browser attach the exact boundary while preserving `Accept: application/json`, `credentials: "include"`, and `X-CSRF-TOKEN`.
32. **What happens if `frontend/npm audit` flags advisories in `next@14`?**
    Inspect whether advisories affect actual attack surfaces used (Kinetic disables `x-powered-by`, does not use Server Actions or `next/image` remote pattern loaders, and terminates rewrites cleanly) rather than forcing a breaking major-version jump (`next@16`) without dedicated migration testing.
