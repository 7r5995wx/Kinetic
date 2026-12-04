CREATE TABLE media_assets (
    id UUID PRIMARY KEY,
    purpose VARCHAR(32) NOT NULL CHECK (purpose IN ('USER_AVATAR', 'WORKSPACE_LOGO')),
    owner_id UUID NOT NULL,
    uploaded_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content_type VARCHAR(64) NOT NULL CHECK (content_type IN ('image/jpeg', 'image/png', 'image/webp')),
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 2097152),
    width INTEGER NOT NULL CHECK (width > 0 AND width <= 4096),
    height INTEGER NOT NULL CHECK (height > 0 AND height <= 4096),
    content BYTEA NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_media_assets_purpose_owner ON media_assets(purpose, owner_id);
CREATE INDEX idx_media_assets_uploaded_by ON media_assets(uploaded_by);

ALTER TABLE users
    ADD COLUMN avatar_media_id UUID REFERENCES media_assets(id) ON DELETE SET NULL;

ALTER TABLE workspaces
    ADD COLUMN description VARCHAR(500);

ALTER TABLE workspaces
    ADD COLUMN logo_media_id UUID REFERENCES media_assets(id) ON DELETE SET NULL;
