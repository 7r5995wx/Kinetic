# Kinetic

> "Move work forward, together."

Kinetic is a collaborative multi-tenant project management web application built as a modular monolith with Java 21 / Spring Boot 4.1.1, Next.js 14 (App Router), and PostgreSQL 17. Teams can organize work in isolated workspaces, manage projects on Kanban boards with optimistic concurrency control, collaborate via real-time STOMP updates and task comments, inspect workspace activity exports, invite members with hashed email tokens, and customize profiles and workspace branding.

[![Kinetic CI](https://github.com/7r5995wx/Kinetic/actions/workflows/ci.yml/badge.svg)](https://github.com/7r5995wx/Kinetic/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21%20LTS-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-6DB33F?logo=springboot&logoColor=white)
![Next.js](https://img.shields.io/badge/Next.js-14%20App%20Router-black?logo=next.js&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-5.6-blue?logo=typescript&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)
![Real-Time](https://img.shields.io/badge/Real--Time-STOMP%20WebSocket-orange)

### Live Deployment

- **Web App**: [https://kinetic-nu-one.vercel.app/](https://kinetic-nu-one.vercel.app/)
- **Backend Health Check**: [https://kinetic-backend-1mxe.onrender.com/api/v1/health](https://kinetic-backend-1mxe.onrender.com/api/v1/health)
- **Repository**: [https://github.com/7r5995wx/Kinetic](https://github.com/7r5995wx/Kinetic)

---

## 1. Screenshots

The assets below are captured from the public web interface (see [`docs/screenshots/README.md`](docs/screenshots/README.md)):

### Interactive Landing-Page Product Preview
Preview of the Kinetic Kanban workflow rendered on the landing page (`ProductShowcase` component using sample data):

![Kinetic Product Showcase](docs/screenshots/product-showcase.png)

### Landing & Sign-In Screens

![Kinetic Landing Page](docs/screenshots/landing-page.png)

![Kinetic Sign In Interface](docs/screenshots/login-page.png)

---

## 2. Core Features

| Area | Implementation | Primary Endpoints |
| :--- | :--- | :--- |
| **Auth & CSRF** | BCrypt (strength 12), session rotation (`migrateSession`), `HttpOnly`/`SameSite=Lax` cookies, `X-CSRF-TOKEN` | `/api/v1/auth/*` |
| **Workspaces & RBAC** | Tenant-scoped queries, `OWNER`/`ADMIN`/`MEMBER` hierarchy, sole-owner safeguard, `404` for outsiders | `/api/v1/workspaces/*` |
| **Kanban & Locking** | Default columns (`To do`, `In progress`, `Done`), contiguous positions, `@Version` checks (`409 VERSION_CONFLICT`) | `/api/v1/projects/*`, `/api/v1/tasks/*` |
| **Real-Time Sync** | Single-use 256-bit WS tickets, STOMP topic authorization, `AFTER_COMMIT` event publishing | `/ws`, `/api/v1/auth/ws-ticket` |
| **Comments & Markdown** | Thread comments with React escaping and strict `http`/`https` link validation (`SafeMarkdown`) | `/api/v1/tasks/{id}/comments`, `/api/v1/comments/{id}` |
| **Activity & Exports** | Transactional audit entries serialized via Jackson, CSV formula-injection neutralization, JSON export | `/api/v1/workspaces/{id}/activities/**` |
| **Workspace Invitations** | 32-byte `SecureRandom` tokens, SHA-256 `token_hash`, `V6` unique pending index, LRU rate limiter | `/api/v1/invitations/*` |
| **Profiles & Branding** | Display name updates, workspace branding (`OWNER`/`ADMIN`), magic-byte validated JPEG/PNG/WebP uploads | `/api/v1/profile/**`, `/api/v1/media/avatars/*` |

### How Key Mechanics Work

- **Authentication & Same-Origin Proxy**: Next.js rewrites `/api/v1/:path*` to the Spring Boot backend (`frontend/next.config.mjs`). Keeping browser REST requests same-origin allows session cookies (`JSESSIONID`) to remain `HttpOnly`, `SameSite=Lax`, and `Secure` in production without third-party cookie rejections. Unsafe HTTP methods require an `X-CSRF-TOKEN` header matching the `XSRF-TOKEN` cookie.
- **Workspace Permissions**: Services resolve a target workspace/project/task/comment back to its parent workspace and verify membership via `WorkspaceAccess`. Non-members receive `404 NOT_FOUND` to avoid exposing workspace IDs; members without sufficient role privileges (`OWNER`/`ADMIN`) receive `403 FORBIDDEN`. Owners cannot remove or demote the final `OWNER`.
- **Optimistic Concurrency & Ordering**: Task ordering inside each column is maintained as contiguous integers (`0, 1, 2, ...`) inside a single transaction. Task updates, moves, and deletes check the client-submitted `version` against the database row and reject stale writes with HTTP `409` (`VERSION_CONFLICT`), prompting the UI to reload current server state.
- **Real-Time Updates**: Because Vercel serverless functions do not terminate persistent WebSocket connections, authenticated clients call `POST /api/v1/auth/ws-ticket` via the same-origin proxy for a 60-second single-use ticket, then connect directly to `/ws` and pass the ticket in the STOMP `CONNECT` header. `RealtimeChannelInterceptor` redeems the ticket once, enforces workspace membership on `/topic/workspaces/{id}` and `/topic/projects/{id}` subscriptions, and blocks direct client `SEND` frames to `/topic/**`. Mutations emit compact change hints via `@TransactionalEventListener(AFTER_COMMIT)`, and reconnects trigger REST refreshes.
- **Invitations, CSV Escaping, & Image Uploads**:
  - Invitations send plaintext tokens in JSON `POST` bodies (`/api/v1/invitations/lookup`, `/api/v1/invitations/accept`) rather than URL paths, persist only SHA-256 hashes, enforce email-matched redemption, and rate-limit public/acceptance attempts (`10 req / 60s` across up to `10,000` tracked IPs).
  - CSV activity exports neutralize formula triggers (`=`, `+`, `-`, `@`, `\t`, `\r`, including after leading whitespace or control characters) by prepending `'` before RFC 4180 quoting.
  - Avatar and workspace logo uploads cap files at `2 MB`, sniff binary magic bytes (JPEG, PNG, WebP only), check image header dimensions (`<= 4096px`, `<= 12 MP`) before decoding pixel arrays, resize proportionally to `<= 512px`, and redraw into clean image buffers to strip metadata before storing `BYTEA` rows in `media_assets`.

---

## 3. Architecture & Technology Stack

Kinetic uses a modular monolith instead of microservices so state mutations and `workspace_activities` audit inserts commit in the same ACID transaction without distributed-coordinator complexity or extra hosting overhead. Modules (`identity`, `workspace`, `media`, `project`, `task`, `comment`, `activity`, `invitation`, `realtime`, `foundation`) communicate through service interfaces and Spring domain events inside one Spring Boot process.

| Layer | Technologies | Role |
| :--- | :--- | :--- |
| **Frontend** | Next.js 14 (App Router), React 18, TypeScript, Tailwind CSS, Radix UI, Lucide | UI, routing, client state, same-origin API rewrites |
| **Backend** | Java 21 LTS, Spring Boot 4.1.1, Spring Security, Spring WebSocket/STOMP, TwelveMonkeys WebP | REST controllers, RBAC, image sanitization, STOMP broker |
| **Database** | PostgreSQL 17, Spring Data JPA, Hibernate 7 (`ddl-auto: validate`), Flyway, HikariCP | Relational persistence, Flyway migrations, `BYTEA` media storage |
| **Testing & CI** | JUnit 5, Spring Boot Test, Vitest, React Testing Library, GitHub Actions | Unit/integration tests (H2 locally, `postgres:17-alpine` in CI) |

### Engineering Documentation & Diagrams

- [Architecture Overview](docs/architecture.md)
- [REST API Contract](docs/api-contract.md)
- [Database Schema & Migrations](docs/database-schema.md)
- [Security Notes](docs/security.md)
- [Realtime STOMP Contract](docs/realtime-contract.md)
- [Deployment Notes](docs/deployment.md)
- Mermaid Diagrams (`docs/diagrams/`): [System Architecture](docs/diagrams/system-architecture.md) · [Auth & CSRF](docs/diagrams/authentication-flow.md) · [Workspace Authorization](docs/diagrams/workspace-authorization.md) · [Realtime Collaboration](docs/diagrams/realtime-collaboration.md) · [Invitations](docs/diagrams/invitation-flow.md) · [Media Pipeline](docs/diagrams/media-flow.md)

---

## 4. Database Migrations

Hibernate `ddl-auto` is set to `validate`. Flyway applies migrations automatically on startup from two locations:
- `backend/src/main/resources/db/migration/` (`V1`–`V5`, `V7`): Core tables (`users`, `workspaces`, `workspace_memberships`, `projects`, `kanban_columns`, `tasks`, `task_comments`, `workspace_activities`, `workspace_invitations`, `media_assets`).
- `backend/src/main/resources/db/vendor/postgresql/` (`V6`): PostgreSQL-only unique partial index enforcing one `PENDING` invitation per `(workspace_id, email_normalized)`. Vendor splitting allows fast local offline H2 tests while validating partial indexes against `postgres:17-alpine` in CI and Neon in deployment.

---

## 5. Local Development Setup

### Prerequisites
- Java 21 LTS (`java -version`)
- Node.js 20 LTS+ & npm 10+
- Docker (optional for local PostgreSQL 17; `./mvnw test` uses embedded H2 by default)

### Backend
```bash
docker compose -f backend/compose.yaml up -d postgres   # optional local Postgres
cd backend
cp .env.example .env
./mvnw spring-boot:run
```
Health check: `http://localhost:8080/api/v1/health` (and `/actuator/health`).

### Frontend
```bash
cd frontend
npm ci
cp .env.example .env.local
npm run dev
```
Open `http://localhost:3000`.

### Environment Variables

| Variable | Scope | Default (Local) | Deployment Example | Description |
| :--- | :--- | :--- | :--- | :--- |
| `BACKEND_API_INTERNAL_URL` | Frontend | *(optional)* | `https://kinetic-backend-1mxe.onrender.com` | Target URL for Next.js `/api/v1/*` proxy rewrite |
| `NEXT_PUBLIC_BACKEND_URL` | Frontend | `http://localhost:8080` | `https://kinetic-backend-1mxe.onrender.com` | Fallback backend origin |
| `NEXT_PUBLIC_WS_URL` | Frontend | `ws://localhost:8080/ws` | `wss://kinetic-backend-1mxe.onrender.com/ws` | Direct STOMP WebSocket URL |
| `DATABASE_URL` | Backend | `jdbc:postgresql://localhost:5432/kinetic` | `jdbc:postgresql://<host>/<db>?sslmode=require` | PostgreSQL JDBC URL |
| `DATABASE_USERNAME` | Backend | `kinetic` | `<db-user>` | Database username |
| `DATABASE_PASSWORD` | Backend | *(local secret)* | *(secret)* | Database password |
| `ALLOWED_ORIGINS` | Backend | `http://localhost:3000` | `https://kinetic-nu-one.vercel.app` | Allowed CORS and WebSocket origin |
| `SESSION_COOKIE_SECURE` | Backend | `false` | `true` | Enables `Secure` flag on session/CSRF cookies |
| `SESSION_COOKIE_SAME_SITE` | Backend | `lax` | `lax` | Session/CSRF `SameSite` attribute |
| `SESSION_TIMEOUT` | Backend | `8h` | `8h` | Server HTTP session expiration |

---

## 6. Testing & CI

### Backend (`cd backend`)
```bash
./mvnw test                 # 118 tests (0 failures): auth, RBAC, migrations, E2E workflows, CSV, media
./mvnw package -DskipTests
```

### Frontend (`cd frontend`)
```bash
npm test                    # 25 suites / 97 tests (Vitest + React Testing Library)
npm run typecheck           # tsc --noEmit
npm run lint                # next lint
npm run build               # Production build verification
```

GitHub Actions (`.github/workflows/ci.yml`) runs the full backend suite against a live `postgres:17-alpine` container (`V1`–`V7` migrations) and all frontend checks on pushes and pull requests to `main`.

---

## 7. Deployment Architecture & Known Limitations

Kinetic runs on Vercel Hobby (Next.js frontend & `/api/v1/*` proxy), Render Free Web Service (Dockerized Java 21 Spring Boot container as non-root user), and Neon Free (PostgreSQL 17 with HikariCP capped at `maximum-pool-size: 5`).

Current limitations:
1. **Invitation Email Delivery**: `InvitationEmailSender` binds `LoggingInvitationEmailSender`, logging redacted dispatch details rather than sending real SMTP/API emails. Production email delivery requires wiring an email provider (such as Resend or SES) with an outbox or `AFTER_COMMIT` dispatch.
2. **Single-Instance In-Memory State**: `WebSocketTicketService`, Spring's STOMP `SimpleBroker`, and `InvitationRateLimiter` (`10,000` IP cap) are process-local; running multiple backend instances would require Redis.
3. **Render Free-Tier Spin-Down**: Inactive Render containers sleep after 15 minutes (~50–60s cold start), disconnecting active sockets until `StompClient` reconnects and reloads REST state.
4. **Frontend `npm audit` Advisories**: `npm audit --omit=dev` flags advisories on `next@14.2.35` (`postcss` and Next.js 14 Server Action / `next/image` `remotePatterns` paths not used by Kinetic); upgrading to Next.js 16 is tracked separately.

---

## 8. License

No open-source license has been designated for this repository yet.
