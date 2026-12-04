package com.kinetic.invitation.api;

import com.kinetic.activity.domain.WorkspaceActivity;
import com.kinetic.activity.repository.WorkspaceActivityRepository;
import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.invitation.domain.InvitationStatus;
import com.kinetic.invitation.domain.WorkspaceInvitation;
import com.kinetic.invitation.email.EmailDeliveryException;
import com.kinetic.invitation.email.InvitationEmailSender;
import com.kinetic.invitation.repository.WorkspaceInvitationRepository;
import com.kinetic.invitation.service.InvitationRateLimiter;
import com.kinetic.invitation.service.InvitationTokenService;
import org.springframework.data.domain.PageRequest;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InvitationControllerIntegrationTest.TestConfig.class)
class InvitationControllerIntegrationTest {

    private static final String PASSWORD = "secure-password-123";

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        TestInvitationEmailSender testInvitationEmailSender() {
            return new TestInvitationEmailSender();
        }
    }

    public static class TestInvitationEmailSender implements InvitationEmailSender {
        private boolean shouldFail = false;
        private int sendCount = 0;
        private String lastRecipient;
        private String lastRawToken;

        public void setShouldFail(boolean fail) {
            this.shouldFail = fail;
        }

        public int getSendCount() {
            return sendCount;
        }

        public String getLastRecipient() {
            return lastRecipient;
        }

        public String getLastRawToken() {
            return lastRawToken;
        }

        public void reset() {
            this.shouldFail = false;
            this.sendCount = 0;
            this.lastRecipient = null;
            this.lastRawToken = null;
        }

        @Override
        public void sendInvitation(String recipientEmail, String workspaceName, String inviterName, String rawToken, Instant expiresAt) {
            if (shouldFail) {
                throw new EmailDeliveryException("Simulated email delivery failure");
            }
            this.sendCount++;
            this.lastRecipient = recipientEmail;
            this.lastRawToken = rawToken;
        }
    }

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
    private InvitationRateLimiter rateLimiter;

    @Autowired
    private InvitationTokenService tokenService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TestInvitationEmailSender emailSender;

    @BeforeEach
    @AfterEach
    void cleanup() {
        activities.deleteAll();
        invitations.deleteAll();
        memberships.deleteAll();
        workspaces.deleteAll();
        users.deleteAll();
        emailSender.reset();
        rateLimiter.clear();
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

    private Workspace createWorkspace(UserAccount owner) {
        Workspace ws = workspaces.save(Workspace.create("Engineering Core", owner.id()));
        memberships.save(WorkspaceMembership.create(ws.id(), owner.id(), WorkspaceRole.OWNER));
        return ws;
    }

    @Test
    void unauthenticatedAccess_rejectedWith401() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);

        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/invitations", ws.id()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonMember_rejectedWith404() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);

        UserAccount outsider = createUser("outsider@example.com", "Outsider");
        MockHttpSession session = login(outsider.email());

        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void memberRole_rejectedWith403() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);

        UserAccount member = createUser("member@example.com", "Member");
        memberships.save(WorkspaceMembership.create(ws.id(), member.id(), WorkspaceRole.MEMBER));
        MockHttpSession session = login(member.email());

        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCanCreateAndListInvitations() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        // Create invitation
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"colleague@example.com\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("colleague@example.com"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.inviterName").value("Owner"));

        // Verify token is hashed and not leaked
        WorkspaceInvitation stored = invitations.findAll().get(0);
        assertThat(stored.tokenHash()).hasSize(64);
        assertThat(stored.tokenHash()).matches("[0-9a-f]{64}");

        // Verify email sender received raw token that hashes to stored hash
        assertThat(emailSender.getSendCount()).isEqualTo(1);
        assertThat(emailSender.getLastRecipient()).isEqualTo("colleague@example.com");
        assertThat(tokenService.hashToken(emailSender.getLastRawToken())).isEqualTo(stored.tokenHash());

        // List invitations
        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value("colleague@example.com"))
                .andExpect(jsonPath("$[0].role").value("ADMIN"));
    }

    @Test
    void validation_rejectsOwnerRoleAndInvalidEmail() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        // Invalid email
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isUnprocessableEntity());

        // Disallowed role: OWNER
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"role\":\"OWNER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicatePendingInvitation_rejectedWith409() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"duplicate@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isCreated());

        // Duplicate with different case
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"Duplicate@Example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void inviteExistingMember_rejectedWith409() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        UserAccount existingMember = createUser("existing@example.com", "Existing Member");
        memberships.save(WorkspaceMembership.create(ws.id(), existingMember.id(), WorkspaceRole.MEMBER));

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"existing@example.com\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isConflict());
    }

    private String tokenBody(String token) {
        return "{\"token\":\"" + token + "\"}";
    }

    @Test
    void publicLookupAndAcceptanceFlow() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);

        String rawToken = tokenService.generateRawToken();
        String tokenHash = tokenService.hashToken(rawToken);
        Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);

        invitations.save(WorkspaceInvitation.create(
                ws.id(),
                "invitee@example.com",
                "invitee@example.com",
                WorkspaceRole.MEMBER,
                tokenHash,
                owner.id(),
                expiresAt
        ));

        // 0. Legacy GET URL-path token endpoint is no longer anonymously permitted
        mockMvc.perform(get("/api/v1/invitations/{token}", rawToken))
                .andExpect(status().isUnauthorized());

        // 1. Anonymous public verification of invitation via POST body
        mockMvc.perform(post("/api/v1/invitations/lookup")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(rawToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaceName").value("Engineering Core"))
                .andExpect(jsonPath("$.inviterName").value("Owner"))
                .andExpect(jsonPath("$.email").value("invitee@example.com"))
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        // 2. Invitee registers & logs in
        UserAccount invitee = createUser("invitee@example.com", "Grace Hopper");
        MockHttpSession inviteeSession = login(invitee.email());

        // 3. Accept invitation via POST body
        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(inviteeSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(rawToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaceId").value(ws.id().toString()))
                .andExpect(jsonPath("$.role").value("MEMBER"));

        // Verify membership created
        assertThat(memberships.findByWorkspaceIdAndUserId(ws.id(), invitee.id())).isPresent();

        // 4. Repeated acceptance attempt rejected with 409
        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(inviteeSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(rawToken)))
                .andExpect(status().isConflict());
    }

    @Test
    void accountMismatch_cannotAcceptOthersInvitation() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);

        String rawToken = tokenService.generateRawToken();
        String tokenHash = tokenService.hashToken(rawToken);

        invitations.save(WorkspaceInvitation.create(
                ws.id(),
                "target@example.com",
                "target@example.com",
                WorkspaceRole.MEMBER,
                tokenHash,
                owner.id(),
                Instant.now().plus(7, ChronoUnit.DAYS)
        ));

        // Impostor logged in with different email
        UserAccount impostor = createUser("impostor@example.com", "Impostor");
        MockHttpSession impostorSession = login(impostor.email());

        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(impostorSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(rawToken)))
                .andExpect(status().isForbidden());
    }

    @Test
    void expiredAndRevokedInvitations_cannotBeAccepted() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);

        // Expired invitation
        String expiredToken = tokenService.generateRawToken();
        invitations.save(WorkspaceInvitation.create(
                ws.id(),
                "expired@example.com",
                "expired@example.com",
                WorkspaceRole.MEMBER,
                tokenService.hashToken(expiredToken),
                owner.id(),
                Instant.now().minus(1, ChronoUnit.DAYS)
        ));

        UserAccount user1 = createUser("expired@example.com", "User 1");
        MockHttpSession session1 = login(user1.email());

        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(session1)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(expiredToken)))
                .andExpect(status().isConflict());

        // Revoked invitation
        String revokedToken = tokenService.generateRawToken();
        WorkspaceInvitation revokedInv = WorkspaceInvitation.create(
                ws.id(),
                "revoked@example.com",
                "revoked@example.com",
                WorkspaceRole.MEMBER,
                tokenService.hashToken(revokedToken),
                owner.id(),
                Instant.now().plus(7, ChronoUnit.DAYS)
        );
        revokedInv.revoke(owner.id());
        invitations.save(revokedInv);

        UserAccount user2 = createUser("revoked@example.com", "User 2");
        MockHttpSession session2 = login(user2.email());

        mockMvc.perform(post("/api/v1/invitations/accept")
                        .session(session2)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(revokedToken)))
                .andExpect(status().isConflict());
    }

    @Test
    void revocationFlow() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        WorkspaceInvitation inv = invitations.save(WorkspaceInvitation.create(
                ws.id(),
                "test@example.com",
                "test@example.com",
                WorkspaceRole.MEMBER,
                tokenService.hashToken("raw-token-123"),
                owner.id(),
                Instant.now().plus(7, ChronoUnit.DAYS)
        ));

        mockMvc.perform(delete("/api/v1/workspaces/{workspaceId}/invitations/{invitationId}", ws.id(), inv.id())
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isNoContent());

        WorkspaceInvitation reloaded = invitations.findById(inv.id()).orElseThrow();
        assertThat(reloaded.status()).isEqualTo(InvitationStatus.REVOKED);
    }

    @Test
    void resendFlow_rotatesTokenRecordsActivityAndRejectsInvalidStates() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        // Create initial invitation
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"resend@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isCreated());

        WorkspaceInvitation initial = invitations.findAll().get(0);
        String oldToken = emailSender.getLastRawToken();
        String oldHash = initial.tokenHash();

        // Resend invitation
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations/{invitationId}/resend", ws.id(), initial.id())
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("resend@example.com"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        WorkspaceInvitation updated = invitations.findById(initial.id()).orElseThrow();
        String newToken = emailSender.getLastRawToken();
        assertThat(emailSender.getSendCount()).isEqualTo(2);
        assertThat(newToken).isNotEqualTo(oldToken);
        assertThat(updated.tokenHash()).isNotEqualTo(oldHash);
        assertThat(tokenService.hashToken(newToken)).isEqualTo(updated.tokenHash());

        // Old token is invalidated
        mockMvc.perform(post("/api/v1/invitations/lookup")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(oldToken)))
                .andExpect(status().isNotFound());

        // New token works
        mockMvc.perform(post("/api/v1/invitations/lookup")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(newToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("resend@example.com"));

        // invitation.resent activity is recorded
        var activityList = activities.findAllByWorkspaceIdOrderByCreatedAtDescIdDesc(ws.id(), PageRequest.of(0, 10)).getContent();
        assertThat(activityList).extracting(WorkspaceActivity::type).contains("invitation.created", "invitation.resent");

        // Revoked invitation cannot be resent
        mockMvc.perform(delete("/api/v1/workspaces/{workspaceId}/invitations/{invitationId}", ws.id(), initial.id())
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations/{invitationId}/resend", ws.id(), initial.id())
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isConflict());
    }

    @Test
    void reinviteAfterExpiration_transitionsOldToExpiredAndCreatesNewPending() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        // Seed an expired invitation still marked PENDING in DB column
        WorkspaceInvitation expiredPending = invitations.save(WorkspaceInvitation.create(
                ws.id(),
                "stale@example.com",
                "stale@example.com",
                WorkspaceRole.MEMBER,
                tokenService.hashToken(tokenService.generateRawToken()),
                owner.id(),
                Instant.now().minus(2, ChronoUnit.DAYS)
        ));

        // Creating a new invitation for the same email should succeed cleanly
        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"stale@example.com\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        WorkspaceInvitation oldReloaded = invitations.findById(expiredPending.id()).orElseThrow();
        assertThat(oldReloaded.status()).isEqualTo(InvitationStatus.EXPIRED);
    }

    @Test
    void rateLimiting_enforces429AndIgnoresSpoofedForwardedHeaders() throws Exception {
        String unknownToken = "f".repeat(64);
        String clientIp = "198.51.100.77";

        for (int i = 0; i < InvitationRateLimiter.MAX_REQUESTS_PER_WINDOW; i++) {
            mockMvc.perform(post("/api/v1/invitations/lookup")
                            .with(csrf().asHeader())
                            .with(req -> {
                                req.setRemoteAddr(clientIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(tokenBody(unknownToken)))
                    .andExpect(status().isNotFound());
        }

        // 11th request from same remoteAddr must return 429 even with spoofed X-Forwarded-For
        mockMvc.perform(post("/api/v1/invitations/lookup")
                        .with(csrf().asHeader())
                        .header("X-Forwarded-For", "10.0.0.99")
                        .with(req -> {
                            req.setRemoteAddr(clientIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tokenBody(unknownToken)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
    }

    @Test
    void emailProviderFailure_rollsBackTransaction() throws Exception {
        UserAccount owner = createUser("owner@example.com", "Owner");
        Workspace ws = createWorkspace(owner);
        MockHttpSession session = login(owner.email());

        // Configure test email sender to simulate failure
        emailSender.setShouldFail(true);

        long countBefore = invitations.count();

        mockMvc.perform(post("/api/v1/workspaces/{workspaceId}/invitations", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"fail@example.com\",\"role\":\"MEMBER\"}"))
                .andExpect(status().is5xxServerError());

        // Assert transaction rolled back and no record saved
        assertThat(invitations.count()).isEqualTo(countBefore);
    }
}
