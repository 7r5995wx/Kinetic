package com.kinetic.e2e;

import com.jayway.jsonpath.JsonPath;
import com.kinetic.activity.repository.WorkspaceActivityRepository;
import com.kinetic.comment.repository.CommentRepository;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.invitation.email.InvitationEmailSender;
import com.kinetic.invitation.repository.WorkspaceInvitationRepository;
import com.kinetic.invitation.service.InvitationRateLimiter;
import com.kinetic.media.repository.MediaAssetRepository;
import com.kinetic.project.repository.KanbanColumnRepository;
import com.kinetic.project.repository.ProjectRepository;
import com.kinetic.realtime.event.RealtimeEvent;
import com.kinetic.realtime.security.RealtimeChannelInterceptor;
import com.kinetic.task.repository.TaskRepository;
import com.kinetic.workspace.repository.WorkspaceMembershipRepository;
import com.kinetic.workspace.repository.WorkspaceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.AbstractSubscribableChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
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
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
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
@Import(KineticEndToEndWorkflowIntegrationTest.TestConfig.class)
class KineticEndToEndWorkflowIntegrationTest {

    private static final String PASSWORD = "KineticSecurePassword!123";

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        CapturingInvitationEmailSender capturingEmailSender() {
            return new CapturingInvitationEmailSender();
        }
    }

    static class CapturingInvitationEmailSender implements InvitationEmailSender {
        private String lastToken;

        @Override
        public void sendInvitation(String recipientEmail, String workspaceName, String inviterName, String rawToken, Instant expiresAt) {
            this.lastToken = rawToken;
        }

        String lastToken() {
            return lastToken;
        }

        void reset() {
            lastToken = null;
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private UserAccountRepository users;
    @Autowired private WorkspaceRepository workspaces;
    @Autowired private WorkspaceMembershipRepository memberships;
    @Autowired private WorkspaceInvitationRepository invitations;
    @Autowired private WorkspaceActivityRepository activities;
    @Autowired private ProjectRepository projects;
    @Autowired private KanbanColumnRepository columns;
    @Autowired private TaskRepository tasks;
    @Autowired private CommentRepository comments;
    @Autowired private MediaAssetRepository mediaAssets;
    @Autowired private InvitationRateLimiter rateLimiter;
    @Autowired private RealtimeChannelInterceptor channelInterceptor;
    @Autowired @Qualifier("brokerChannel") private AbstractSubscribableChannel brokerChannel;
    @Autowired private CapturingInvitationEmailSender emailSender;

    private final List<String> brokerPayloads = new CopyOnWriteArrayList<>();
    private ChannelInterceptor brokerCapture;

    @BeforeEach
    void setup() {
        cleanupData();
        brokerPayloads.clear();
        brokerCapture = new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                Object payload = message.getPayload();
                if (payload instanceof byte[] bytes) {
                    brokerPayloads.add(new String(bytes, StandardCharsets.UTF_8));
                } else if (payload instanceof RealtimeEvent event) {
                    brokerPayloads.add(event.type() + ":" + event.resourceId());
                } else if (payload != null) {
                    brokerPayloads.add(payload.toString());
                }
                return message;
            }
        };
        brokerChannel.addInterceptor(brokerCapture);
    }

    @AfterEach
    void teardown() {
        if (brokerCapture != null) {
            brokerChannel.removeInterceptor(brokerCapture);
        }
        cleanupData();
    }

    private void cleanupData() {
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
        emailSender.reset();
        rateLimiter.clear();
    }

    @Test
    void accountLifecycle_enforcesCsrfSessionPersistenceAndInvalidCredentials() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"No Csrf\",\"email\":\"nocsrf@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden());

        MockHttpSession session = registerAndLogin("Owner User", "owner@example.com");
        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("owner@example.com"));

        mockMvc.perform(post("/api/v1/auth/logout").session(session).with(csrf().asHeader()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"owner@example.com\",\"password\":\"wrong-password-attempt\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        MockHttpSession renewedSession = login("owner@example.com");
        mockMvc.perform(get("/api/v1/auth/me").session(renewedSession))
                .andExpect(status().isOk());
    }

    @Test
    void workspaceInvitationsAndTenantIsolation_enforcesRolesMismatchAndReplayGuards() throws Exception {
        MockHttpSession ownerSession = registerAndLogin("Owner User", "owner@example.com");
        MockHttpSession outsiderSession = registerAndLogin("Outsider User", "outsider@example.com");
        String workspaceId = createWorkspace(ownerSession, "Kinetic Core");

        mockMvc.perform(get("/api/v1/workspaces/{id}", workspaceId).session(outsiderSession))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/workspaces/{id}/invitations", workspaceId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.com\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isCreated());
        String adminToken = emailSender.lastToken();
        assertThat(adminToken).isNotBlank();

        mockMvc.perform(post("/api/v1/invitations/lookup")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaceName").value("Kinetic Core"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.role").value("ADMIN"));

        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(outsiderSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminToken + "\"}"))
                .andExpect(status().isForbidden());

        MockHttpSession adminSession = registerAndLogin("Admin User", "admin@example.com");
        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(adminSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(adminSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminToken + "\"}"))
                .andExpect(status().isConflict());

        MvcResult tempInvite = mockMvc.perform(post("/api/v1/workspaces/{id}/invitations", workspaceId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"temp@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String tempInvId = JsonPath.read(tempInvite.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(post("/api/v1/workspaces/{id}/invitations/{invId}/resend", workspaceId, tempInvId)
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());
        String tempResentToken = emailSender.lastToken();

        mockMvc.perform(delete("/api/v1/workspaces/{id}/invitations/{invId}", workspaceId, tempInvId)
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(outsiderSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + tempResentToken + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void profilesAvatarsAndBranding_enforcesPermissionsAndSharedWorkspaceMediaAccess() throws Exception {
        MockHttpSession ownerSession = registerAndLogin("Owner User", "owner@example.com");
        MockHttpSession adminSession = registerAndLogin("Admin User", "admin@example.com");
        MockHttpSession memberSession = registerAndLogin("Member User", "member@example.com");
        MockHttpSession outsiderSession = registerAndLogin("Outsider User", "outsider@example.com");

        String workspaceId = createWorkspace(ownerSession, "Brand Workspace");
        addMember(ownerSession, workspaceId, "admin@example.com", "ADMIN");
        addMember(ownerSession, workspaceId, "member@example.com", "MEMBER");

        MvcResult avatarRes = mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(createImageMultipart("file", "owner.png", "image/png", "png"))
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andReturn();
        String ownerAvatarUrl = JsonPath.read(avatarRes.getResponse().getContentAsString(), "$.avatarUrl");

        mockMvc.perform(patch("/api/v1/profile")
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Chief Owner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Chief Owner"));

        mockMvc.perform(get(ownerAvatarUrl).session(memberSession))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        mockMvc.perform(get(ownerAvatarUrl).session(outsiderSession))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", workspaceId)
                        .session(adminSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kinetic Enterprise\",\"description\":\"Core engineering hub\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Kinetic Enterprise"));

        mockMvc.perform(multipart("/api/v1/workspaces/{id}/logo", workspaceId)
                        .file(createImageMultipart("file", "ws-logo.jpg", "image/jpeg", "jpg"))
                        .session(adminSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/workspaces/{id}/logo", workspaceId).session(memberSession))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"));

        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", workspaceId)
                        .session(memberSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unauthorized\",\"description\":\"No\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void kanbanCollaborationCommentsCsvAndRealtime_enforcesOptimisticLockingAndTopicIsolation() throws Exception {
        MockHttpSession ownerSession = registerAndLogin("Chief Owner", "owner@example.com");
        MockHttpSession memberSession = registerAndLogin("Member User", "member@example.com");
        MockHttpSession outsiderSession = registerAndLogin("Outsider User", "outsider@example.com");

        MvcResult avatarRes = mockMvc.perform(multipart("/api/v1/profile/avatar")
                        .file(createImageMultipart("file", "owner.png", "image/png", "png"))
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andReturn();
        String ownerAvatarUrl = JsonPath.read(avatarRes.getResponse().getContentAsString(), "$.avatarUrl");

        String workspaceId = createWorkspace(ownerSession, "Engineering Workspace");
        addMember(ownerSession, workspaceId, "member@example.com", "MEMBER");

        MvcResult projRes = mockMvc.perform(post("/api/v1/workspaces/{id}/projects", workspaceId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Release V1\",\"description\":\"Launch milestones\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String projectId = JsonPath.read(projRes.getResponse().getContentAsString(), "$.id");

        MvcResult colsRes = mockMvc.perform(get("/api/v1/projects/{id}/columns", projectId).session(memberSession))
                .andExpect(status().isOk())
                .andReturn();
        String colTodoId = JsonPath.read(colsRes.getResponse().getContentAsString(), "$[0].id");
        String colInProgressId = JsonPath.read(colsRes.getResponse().getContentAsString(), "$[1].id");

        String memberWsTicket = issueWsTicket(memberSession);
        var memberStompPrincipal = connectWithTicket(memberWsTicket);

        StompHeaderAccessor replayConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
        replayConnect.setNativeHeader("ticket", memberWsTicket);
        assertThatThrownBy(() -> channelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], replayConnect.getMessageHeaders()), null))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);

        StompHeaderAccessor memberSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        memberSub.setDestination("/topic/projects/" + projectId);
        memberSub.setUser(memberStompPrincipal);
        assertThatCode(() -> channelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], memberSub.getMessageHeaders()), null)).doesNotThrowAnyException();

        var outsiderPrincipal = connectWithTicket(issueWsTicket(outsiderSession));
        StompHeaderAccessor outsiderSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        outsiderSub.setDestination("/topic/projects/" + projectId);
        outsiderSub.setUser(outsiderPrincipal);
        assertThatThrownBy(() -> channelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], outsiderSub.getMessageHeaders()), null))
                .isInstanceOf(RuntimeException.class);

        StompHeaderAccessor clientSend = StompHeaderAccessor.create(StompCommand.SEND);
        clientSend.setDestination("/topic/projects/" + projectId);
        clientSend.setUser(memberStompPrincipal);
        assertThatThrownBy(() -> channelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], clientSend.getMessageHeaders()), null))
                .isInstanceOf(AccessDeniedException.class);

        String taskBody = "{\"title\":\"=SUM(A1:A2) Task\",\"description\":\"Initial\",\"columnId\":\"" + colTodoId + "\",\"priority\":\"HIGH\"}";
        MvcResult taskRes = mockMvc.perform(post("/api/v1/projects/{id}/tasks", projectId)
                        .session(memberSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(taskBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(0))
                .andReturn();
        String taskId = JsonPath.read(taskRes.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(patch("/api/v1/tasks/{id}", taskId)
                        .session(memberSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"=SUM(A1:A2) Task\",\"description\":\"Member edit\",\"priority\":\"URGENT\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(patch("/api/v1/tasks/{id}", taskId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Stale overwrite\",\"description\":\"Owner edit\",\"priority\":\"LOW\",\"version\":0}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/tasks/{id}/move", taskId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"columnId\":\"" + colInProgressId + "\",\"position\":0,\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.columnId").value(colInProgressId));

        mockMvc.perform(post("/api/v1/tasks/{id}/comments", taskId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"**Ready** [Docs](https://example.com)\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorName").value("Chief Owner"))
                .andExpect(jsonPath("$.authorAvatarUrl").value(ownerAvatarUrl));

        MvcResult csvRes = mockMvc.perform(get("/api/v1/workspaces/{id}/activities/export/csv", workspaceId)
                        .session(memberSession))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("text/csv")))
                .andReturn();
        String csvContent = csvRes.getResponse().getContentAsString();
        assertThat(csvContent).contains("Chief Owner");
        assertThat(csvContent).contains("=SUM(A1:A2) Task");
        assertThat(csvContent).contains("comment.created");

        assertThat(brokerPayloads).anyMatch(p -> p.contains("task.created"));
        assertThat(brokerPayloads).anyMatch(p -> p.contains("task.moved"));
        assertThat(brokerPayloads).anyMatch(p -> p.contains("comment.created"));

        MvcResult reloadedTask = mockMvc.perform(get("/api/v1/tasks/{id}", taskId).session(ownerSession))
                .andExpect(status().isOk())
                .andReturn();
        Number currentVersion = JsonPath.read(reloadedTask.getResponse().getContentAsString(), "$.version");
        mockMvc.perform(delete("/api/v1/tasks/{id}", taskId)
                        .param("version", String.valueOf(currentVersion.longValue()))
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/workspaces/{id}/activities", workspaceId).session(memberSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("task.deleted"));
    }

    private String createWorkspace(MockHttpSession session, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/workspaces")
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private void addMember(MockHttpSession ownerSession, String workspaceId, String email, String role) throws Exception {
        mockMvc.perform(post("/api/v1/workspaces/{id}/members", workspaceId)
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"role\":\"" + role + "\"}"))
                .andExpect(status().isOk());
    }

    private String issueWsTicket(MockHttpSession session) throws Exception {
        MvcResult ticketRes = mockMvc.perform(post("/api/v1/auth/ws-ticket")
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(ticketRes.getResponse().getContentAsString(), "$.ticket");
    }

    private java.security.Principal connectWithTicket(String wsTicket) {
        StompHeaderAccessor connectHeaders = StompHeaderAccessor.create(StompCommand.CONNECT);
        connectHeaders.setNativeHeader("ticket", wsTicket);
        Message<?> connected = channelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], connectHeaders.getMessageHeaders()), null);
        return StompHeaderAccessor.wrap(connected).getUser();
    }

    private MockHttpSession registerAndLogin(String displayName, String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"" + displayName + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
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

    private MockMultipartFile createImageMultipart(String part, String filename, String mime, String format) throws IOException {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(79, 70, 229));
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return new MockMultipartFile(part, filename, mime, baos.toByteArray());
    }
}
