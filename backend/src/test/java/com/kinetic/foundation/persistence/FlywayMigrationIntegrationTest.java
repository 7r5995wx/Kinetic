package com.kinetic.foundation.persistence;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class FlywayMigrationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void initialMigrationCreatesUsersTable() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'users' AND LOWER(COLUMN_NAME) = 'password_hash'",
                Integer.class
        );

        assertThat(count).isEqualTo(1);
    }

    @Test
    void secondMigrationCreatesWorkspaceProjectAndTaskTables() {
        for (String table : new String[]{"workspaces", "workspace_memberships", "projects", "kanban_columns", "tasks"}) {
            Integer tableCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = ?",
                    Integer.class,
                    table
            );
            assertThat(tableCount).as("Table " + table + " should exist").isEqualTo(1);
        }

        Integer versionCol = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'tasks' AND LOWER(COLUMN_NAME) = 'version'",
                Integer.class
        );
        assertThat(versionCol).isEqualTo(1);
    }

    @Test
    void fourthMigrationCreatesWorkspaceActivitiesTable() {
        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = 'workspace_activities'",
                Integer.class
        );
        assertThat(tableCount).isEqualTo(1);

        for (String col : new String[]{"id", "workspace_id", "actor_id", "type", "description", "project_id", "task_id", "payload", "created_at"}) {
            Integer colCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'workspace_activities' AND LOWER(COLUMN_NAME) = ?",
                    Integer.class,
                    col
            );
            assertThat(colCount).as("Column " + col + " should exist in workspace_activities").isEqualTo(1);
        }
    }

    @Test
    void fifthMigrationCreatesWorkspaceInvitationsTable() {
        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = 'workspace_invitations'",
                Integer.class
        );
        assertThat(tableCount).isEqualTo(1);

        for (String col : new String[]{
                "id", "workspace_id", "email", "email_normalized", "role", "token_hash",
                "invited_by", "status", "created_at", "expires_at", "accepted_at",
                "accepted_by", "revoked_at", "revoked_by", "version"
        }) {
            Integer colCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'workspace_invitations' AND LOWER(COLUMN_NAME) = ?",
                    Integer.class,
                    col
            );
            assertThat(colCount).as("Column " + col + " should exist in workspace_invitations").isEqualTo(1);
        }
    }

    @Test
    void sixthMigrationEnforcesUniquePendingInvitationPerWorkspaceAndEmail() {
        UUID userId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        Timestamp expires = Timestamp.from(Instant.now().plusSeconds(3600));

        jdbcTemplate.update(
                "INSERT INTO users (id, email, email_normalized, display_name, password_hash) VALUES (?, ?, ?, ?, ?)",
                userId, "flyway@example.com", "flyway@example.com", "Flyway User", "hash"
        );
        jdbcTemplate.update(
                "INSERT INTO workspaces (id, name, created_by) VALUES (?, ?, ?)",
                workspaceId, "Flyway Workspace", userId
        );

        try {
            // Multiple non-PENDING invitations for same workspace & email are permitted
            jdbcTemplate.update(
                    "INSERT INTO workspace_invitations (id, workspace_id, email, email_normalized, role, token_hash, invited_by, status, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), workspaceId, "invitee@example.com", "invitee@example.com", "MEMBER", "a".repeat(64), userId, "REVOKED", expires
            );
            jdbcTemplate.update(
                    "INSERT INTO workspace_invitations (id, workspace_id, email, email_normalized, role, token_hash, invited_by, status, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), workspaceId, "invitee@example.com", "invitee@example.com", "MEMBER", "b".repeat(64), userId, "EXPIRED", expires
            );

            // First PENDING invitation succeeds
            jdbcTemplate.update(
                    "INSERT INTO workspace_invitations (id, workspace_id, email, email_normalized, role, token_hash, invited_by, status, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), workspaceId, "invitee@example.com", "invitee@example.com", "MEMBER", "c".repeat(64), userId, "PENDING", expires
            );

            // Second PENDING invitation for same workspace & email violates unique constraint
            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO workspace_invitations (id, workspace_id, email, email_normalized, role, token_hash, invited_by, status, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), workspaceId, "invitee@example.com", "invitee@example.com", "MEMBER", "d".repeat(64), userId, "PENDING", expires
            )).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.update("DELETE FROM workspace_invitations WHERE workspace_id = ?", workspaceId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
    }

    @Test
    void seventhMigrationCreatesMediaAssetsAndProfileBrandingColumns() {
        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = 'media_assets'",
                Integer.class
        );
        assertThat(tableCount).isEqualTo(1);

        for (String col : new String[]{
                "id", "purpose", "owner_id", "uploaded_by", "content_type",
                "size_bytes", "width", "height", "content", "created_at"
        }) {
            Integer colCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'media_assets' AND LOWER(COLUMN_NAME) = ?",
                    Integer.class,
                    col
            );
            assertThat(colCount).as("Column " + col + " should exist in media_assets").isEqualTo(1);
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'users' AND LOWER(COLUMN_NAME) = 'avatar_media_id'",
                Integer.class
        )).isEqualTo(1);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'workspaces' AND LOWER(COLUMN_NAME) = 'description'",
                Integer.class
        )).isEqualTo(1);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'workspaces' AND LOWER(COLUMN_NAME) = 'logo_media_id'",
                Integer.class
        )).isEqualTo(1);
    }
}
