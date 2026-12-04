# System Architecture Diagram

Kinetic is a modular monolith deployed across three cloud tiers: a Next.js frontend on Vercel with a same-origin REST proxy (`/api/v1/*`), a Java 21 / Spring Boot backend on Render, and managed PostgreSQL 17 on Neon with Flyway migrations (`V1`–`V7`).

```mermaid
flowchart TD
    Browser["Browser Client (Next.js App Router, React 18, STOMP WS Client)"]

    subgraph Vercel["Vercel Edge & Frontend"]
        NextProxy["Next.js Rewrite Proxy (/api/v1/:path* -> Render)"]
        Pages["App Router UI (/dashboard, /profile, /workspaces/*, /invitations/*)"]
    end

    subgraph Render["Render Container (Spring Boot 4.1.1, Java 21 LTS)"]
        Security["Spring Security (Session Cookie + X-CSRF-TOKEN Filter)"]
        Controllers["Domain REST Controllers (/api/v1/*)"]
        Services["Transactional Services & WorkspaceAccess RBAC"]
        ImageProc["ImageProcessingService (Magic Bytes, Bomb Guard, Sanitize)"]
        Broker["STOMP SimpleBroker (/topic/workspaces/*, /topic/projects/*)"]
        TicketSvc["WebSocketTicketService (Single-Use 256-bit Tickets)"]
        RateLimiter["InvitationRateLimiter (Bounded In-Memory LRU)"]
    end

    subgraph Neon["Neon PostgreSQL 17"]
        Flyway["Flyway Migrations (V1-V5, V7 + V6 PostgreSQL Vendor Index)"]
        DB["Relational Tables + media_assets BYTEA Storage"]
    end

    Browser -->|"Same-Origin HTTPS + Credentials"| Pages
    Browser -->|"Same-Origin REST (/api/v1/*)"| NextProxy
    NextProxy -->|"Forward Cookies & Headers"| Security
    Security --> Controllers
    Controllers --> Services
    Controllers --> ImageProc
    Controllers --> RateLimiter
    Services -->|"JDBC / HikariCP (max-pool-size 5)"| DB
    Flyway -->|"Applied at Startup Before JPA Validation"| DB

    Browser -->|"POST /api/v1/auth/ws-ticket"| NextProxy
    NextProxy --> TicketSvc
    Browser -->|"Direct WSS Handshake + STOMP CONNECT Ticket"| Broker
    Services -.->|"AFTER_COMMIT Domain Events"| Broker
    Broker -.->|"Compact Change Hints"| Browser
```
