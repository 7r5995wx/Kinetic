CREATE UNIQUE INDEX uq_workspace_invitations_pending
    ON workspace_invitations(workspace_id, email_normalized)
    WHERE status = 'PENDING';
