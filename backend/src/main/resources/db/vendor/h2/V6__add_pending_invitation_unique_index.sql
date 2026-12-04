ALTER TABLE workspace_invitations
    ADD COLUMN pending_email_guard VARCHAR(255)
    GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN email_normalized ELSE NULL END);

CREATE UNIQUE INDEX uq_workspace_invitations_pending
    ON workspace_invitations(workspace_id, pending_email_guard);
