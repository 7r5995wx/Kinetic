package com.kinetic.identity.api;

import com.kinetic.activity.domain.WorkspaceActivity;
import com.kinetic.activity.repository.WorkspaceActivityRepository;
import com.kinetic.comment.domain.Comment;
import com.kinetic.comment.repository.CommentRepository;
import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.invitation.email.InvitationEmailSender;
import com.kinetic.invitation.repository.WorkspaceInvitationRepository;
import com.kinetic.media.repository.MediaAssetRepository;
import com.kinetic.project.domain.KanbanColumn;
import com.kinetic.project.domain.Project;
import com.kinetic.project.repository.KanbanColumnRepository;
import com.kinetic.project.repository.ProjectRepository;
import com.kinetic.task.domain.Task;
import com.kinetic.task.domain.TaskPriority;
import com.kinetic.task.repository.TaskRepository;
import com.kinetic.workspace.domain.Workspace;
import com.kinetic.workspace.domain.WorkspaceMembership;
import com.kinetic.workspace.repository.WorkspaceMembershipRepository;
import com.kinetic.workspace.repository.WorkspaceRepository;
import com.kinetic.workspace.security.WorkspaceRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileControllerIntegrationTest {

    private static final String PASSWORD = "secure-password-123";
    private static final byte[] VALID_1X1_WEBP = Base64.getDecoder().decode(
            "UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoBAAEAAwA0JaQAA3AA/vuUAAA="
    );

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserAccountRepository users;
    @Autowired
    private WorkspaceRepository workspaces;
    @Autowired
    private WorkspaceMembershipRepository memberships;
    @Autowired
    private WorkspaceInvitationRepository invitations;
    @Autowired
    private WorkspaceActivityRepository activities;
    @Autowired
    private ProjectRepository projects;
    @Autowired
    private KanbanColumnRepository columns;
    @Autowired
    private TaskRepository tasks;
    @Autowired
    private CommentRepository comments;
    @Autowired
    private MediaAssetRepository mediaAssets;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    @AfterEach
    void cleanup() {
        comments.deleteAll();
        tasks.deleteAll();
        columns.deleteAll();
        projects.deleteAll();
        activities.deleteAll();
        invitations.deleteAll();
        memberships.deleteAll();
        workspaces.deleteAll();
        users.deleteAll();
        mediaAssets.deleteAll();
    }

    @Test
    void unauthenticatedRequestsToProfileAndAvatarEndpointsAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/profile"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(patch("/api/v1/profile")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Hacker\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/media/avatars/{id}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updatesDisplayNameWithValidationAndPreservesEmailImmutability() throws Exception {
        UserAccount user = createUser("alex@example.com", "Alex Old");
        MockHttpSession session = login("alex@example.com");

        // Attempt email modification along with valid trimmed displayName -> email stays unchanged
        mockMvc.perform(patch("/api/v1/profile")
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"  Alex   Rivera  \",\"email\":\"hijack@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Alex Rivera"))
                .andExpect(jsonPath("$.email").value("alex@example.com"));

        UserAccount reloaded = users.findById(user.id()).orElseThrow();
        assertThat(reloaded.email()).isEqualTo("alex@example.com");
        assertThat(reloaded.displayName()).isEqualTo("Alex Rivera");

        // Reject short / blank / control-character display names
        mockMvc.perform(patch("/api/v1/profile")
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"  A  \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(patch("/api/v1/profile")
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Bad\\nName\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void uploadsReplacesAndRemovesAvatarAndCleansUpOrphanedMediaRows() throws Exception {
        UserAccount user = createUser("ava@example.com", "Ava");
        MockHttpSession session = login("ava@example.com");

        MockMultipartFile firstPng = new MockMultipartFile(
                "file",
                "first.png",
                "image/png",
                createImageBytes(48, 48, "png")
        );

        MvcResult firstUpload = mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(firstPng)
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(containsString("/api/v1/media/avatars/")))
                .andReturn();

        UserAccount afterFirst = users.findById(user.id()).orElseThrow();
        UUID firstMediaId = afterFirst.avatarMediaId();
        assertThat(firstMediaId).isNotNull();
        assertThat(mediaAssets.count()).isEqualTo(1);
        assertThat(firstUpload.getResponse().getContentAsString()).contains("/api/v1/media/avatars/" + firstMediaId);

        // Replace with WebP avatar -> re-encoded to PNG and old asset deleted cleanly
        MockMultipartFile webpFile = new MockMultipartFile(
                "file",
                "second.webp",
                "image/webp",
                VALID_1X1_WEBP
        );

        mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(webpFile)
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());

        UserAccount afterSecond = users.findById(user.id()).orElseThrow();
        UUID secondMediaId = afterSecond.avatarMediaId();
        assertThat(secondMediaId).isNotNull().isNotEqualTo(firstMediaId);
        assertThat(mediaAssets.count()).isEqualTo(1);
        assertThat(mediaAssets.findById(firstMediaId)).isEmpty();
        assertThat(mediaAssets.findById(secondMediaId)).isPresent();

        // Remove avatar -> clears FK and deletes media row
        mockMvc.perform(delete("/api/v1/profile/avatar")
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").isEmpty());

        assertThat(users.findById(user.id()).orElseThrow().avatarMediaId()).isNull();
        assertThat(mediaAssets.count()).isZero();

        mockMvc.perform(get("/api/v1/media/avatars/{id}", secondMediaId).session(session))
                .andExpect(status().isNotFound());
    }

    @Test
    void enforcesSharedWorkspaceAuthorizationAndSecurityHeadersOnAvatarRetrieval() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner User");
        UserAccount teammate = createUser("teammate@example.com", "Teammate");
        UserAccount outsider = createUser("outsider@example.com", "Outsider");

        Workspace ws = workspaces.save(Workspace.create("Shared WS", owner.id()));
        memberships.save(WorkspaceMembership.create(ws.id(), owner.id(), WorkspaceRole.OWNER));
        memberships.save(WorkspaceMembership.create(ws.id(), teammate.id(), WorkspaceRole.MEMBER));

        MockHttpSession ownerSession = login("owner@example.com");
        MockMultipartFile jpeg = new MockMultipartFile(
                "file",
                "avatar.jpg",
                "image/jpeg",
                createImageBytes(80, 80, "jpg")
        );
        mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(jpeg)
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());

        UUID mediaId = users.findById(owner.id()).orElseThrow().avatarMediaId();
        String avatarPath = "/api/v1/media/avatars/" + mediaId;

        // Self fetch succeeds with private Cache-Control and nosniff
        mockMvc.perform(get(avatarPath).session(ownerSession))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        // Shared workspace teammate fetch succeeds
        MockHttpSession teammateSession = login("teammate@example.com");
        mockMvc.perform(get(avatarPath).session(teammateSession))
                .andExpect(status().isOk());

        // Outsider with no shared workspace gets 404
        MockHttpSession outsiderSession = login("outsider@example.com");
        mockMvc.perform(get(avatarPath).session(outsiderSession))
                .andExpect(status().isNotFound());

        // Profile name + avatar propagate to members, comments, activities, and admin invitations
        Project project = projects.save(Project.create(ws.id(), "Core", null, owner.id()));
        KanbanColumn col = columns.save(KanbanColumn.create(project.id(), "To Do", 0));
        Task task = tasks.save(Task.create(project.id(), col.id(), "Review PR", null, TaskPriority.MEDIUM, null, null, 0, owner.id()));
        comments.save(Comment.create(task.id(), owner.id(), "Looks great"));
        activities.save(WorkspaceActivity.create(ws.id(), owner.id(), "task.created", "Created task", project.id(), task.id(), null));

        mockMvc.perform(get("/api/v1/workspaces/{id}/members", ws.id()).session(teammateSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayName").isNotEmpty())
                .andExpect(jsonPath("$[?(@.userId=='" + owner.id() + "')].avatarUrl").value(hasItem(avatarPath)));

        mockMvc.perform(get("/api/v1/tasks/{taskId}/comments", task.id()).session(teammateSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].authorName").value("Owner User"))
                .andExpect(jsonPath("$.items[0].authorAvatarUrl").value(avatarPath));

        mockMvc.perform(get("/api/v1/workspaces/{id}/activities", ws.id()).session(teammateSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].actorName").value("Owner User"))
                .andExpect(jsonPath("$.items[0].actorAvatarUrl").value(avatarPath));

        mockMvc.perform(post("/api/v1/workspaces/{id}/invitations", ws.id())
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.inviterName").value("Owner User"))
                .andExpect(jsonPath("$.inviterAvatarUrl").value(avatarPath));
    }

    @Test
    void rejectsDisguisedSvgAndOversizedAvatarUploads() throws Exception {
        createUser("badupload@example.com", "Tester");
        MockHttpSession session = login("badupload@example.com");

        MockMultipartFile svg = new MockMultipartFile(
                "file",
                "avatar.png",
                "image/png",
                "<svg onload=\"alert(1)\"/>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(svg)
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_MEDIA"));

        byte[] oversized = new byte[2 * 1024 * 1024 + 512];
        MockMultipartFile tooBig = new MockMultipartFile("file", "big.png", "image/png", oversized);
        mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(tooBig)
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    private UserAccount createUser(String email, String displayName) {
        return users.save(UserAccount.register(email, email.toLowerCase(), displayName, passwordEncoder.encode(PASSWORD)));
    }

    private MockHttpSession login(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private byte[] createImageBytes(int width, int height, String format) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(99, 102, 241));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return baos.toByteArray();
    }
}
