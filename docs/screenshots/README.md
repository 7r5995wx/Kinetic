# Portfolio Screenshots Inventory & Capture Guide

## Existing Verified Screenshots
These screenshots currently live in `docs/screenshots/` and were captured from the live deployed application:
- [`landing-page.png`](landing-page.png) — Kinetic landing experience
- [`login-page.png`](login-page.png) — Authentication interface with CSRF/session flow
- [`product-showcase.png`](product-showcase.png) — Kanban board showcase with real-time state and task version badges

## Recommended Interactive Screenshots to Capture
Browser automation binaries (Playwright / Puppeteer / ChromeDriver) are not configured in this repository, so authenticated interactive feature screens were not auto-captured during Phase 5. To expand the portfolio gallery using synthetic demo data only (never real user accounts), capture the following screenshots cleanly against a local or demo workspace:

1. **`dashboard.png`** (`1440x900`) — Workspaces grid showing custom workspace logos, descriptions, and empty/create actions.
2. **`kanban-board.png`** (`1440x900`) — Project board showing `Live` STOMP badge, priority filter, columns (`To do`, `In progress`, `Done`), and version indicators (`v0`, `v1`).
3. **`task-detail-comments.png`** (`1440x900`) — Task detail view showing Markdown discussion comments with user avatars and version history.
4. **`activity-feed.png`** (`1440x900`) — Workspace audit timeline showing actor avatars, event badges, and `Export CSV` / `Export JSON` actions.
5. **`workspace-invitations.png`** (`1440x900`) — Pending invitations table and `Invite Team Member` dialog in Workspace Settings.
6. **`user-profile.png`** (`1440x900`) — `/profile` page displaying avatar upload/removal controls, display name input, and read-only account email.
7. **`workspace-branding.png`** (`1440x900`) — Workspace Branding card on `/workspaces/[workspaceId]/settings` showing workspace logo upload, name, and description.
8. **`mobile-dashboard.png`** (`390x844`) — Mobile viewport showing accessible slide-over navigation drawer and responsive workspace cards.
