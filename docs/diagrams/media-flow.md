# User Avatar & Workspace Logo Media Flow Diagram

Media uploads never trust filenames or client `Content-Type` headers. Images pass strict byte-limit, magic-byte signature, decompression-bomb header bounds, proportional resize, and clean buffer re-encoding checks before being saved via `MediaStorage` (`PostgresMediaStorage`) and retrieved exclusively by authorized users.

```mermaid
flowchart LR
    Upload["Browser Multipart Upload (max 2 MB / max-request 3 MB)"] --> SizeCheck{"Size <= 2 MB?"}
    SizeCheck -->|No| Err413["413 PAYLOAD_TOO_LARGE"]
    SizeCheck -->|Yes| Magic["Magic-Byte Sniffing (JPEG FF D8 FF, PNG 89 50 4E 47, WebP RIFF/WEBP)"]

    Magic -->|Invalid/SVG/EXE/HTML| Err422["422 INVALID_MEDIA"]
    Magic -->|Valid Magic Header| Bounds["ImageReader Header Check (w <= 4096, h <= 4096, w*h <= 12MP)"]
    Bounds -->|Exceeded/Corrupt| Err422
    Bounds -->|Safe Bounds| Redraw["Decode, Resize <= 512px & Redraw Clean Buffer (Strips EXIF/tEXt Metadata)"]

    Redraw --> Store["PostgresMediaStorage -> media_assets (BYTEA) + Update FK + Purge Orphan Rows"]
    Store --> Fetch["Authorized GET (/api/v1/media/avatars/{id} or /api/v1/workspaces/{id}/logo)"]
    Fetch --> Auth{"Self / Shared Workspace Member / Workspace Member?"}
    Auth -->|No| Err404["404 NOT_FOUND"]
    Auth -->|Yes| Headers["200 OK Binary Image (Cache-Control: private, X-Content-Type-Options: nosniff)"]
```
