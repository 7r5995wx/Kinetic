package com.kinetic.workspace.api;

import com.kinetic.activity.repository.WorkspaceActivityRepository;
import com.kinetic.identity.domain.UserAccount;
import com.kinetic.identity.repository.UserAccountRepository;
import com.kinetic.media.repository.MediaAssetRepository;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
class WorkspaceBrandingIntegrationTest {

    private static final String PASSWORD = "secure-password-123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserAccountRepository users;
    @Autowired
    private WorkspaceRepository workspaces;
    @Autowired
    private WorkspaceMembershipRepository memberships;
    @Autowired
    private WorkspaceActivityRepository activities;
    @Autowired
    private MediaAssetRepository mediaAssets;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    @AfterEach
    void cleanup() {
        activities.deleteAll();
        memberships.deleteAll();
        workspaces.deleteAll();
        users.deleteAll();
        mediaAssets.deleteAll();
    }

    @Test
    void ownerAndAdminCanManageBrandingAndLogoWhileMemberIsReadOnlyAndOutsiderGets404() throws Exception {
        UserAccount owner = createUser("ws-owner@example.com", "Owner");
        UserAccount admin = createUser("ws-admin@example.com", "Admin");
        UserAccount member = createUser("ws-member@example.com", "Member");
        createUser("ws-outsider@example.com", "Outsider");

        Workspace ws = workspaces.save(Workspace.create("Acme Workspace", owner.id()));
        memberships.save(WorkspaceMembership.create(ws.id(), owner.id(), WorkspaceRole.OWNER));
        memberships.save(WorkspaceMembership.create(ws.id(), admin.id(), WorkspaceRole.ADMIN));
        memberships.save(WorkspaceMembership.create(ws.id(), member.id(), WorkspaceRole.MEMBER));

        MockHttpSession ownerSession = login("ws-owner@example.com");
        MockHttpSession adminSession = login("ws-admin@example.com");
        MockHttpSession memberSession = login("ws-member@example.com");
        MockHttpSession outsiderSession = login("ws-outsider@example.com");

        // Owner updates workspace name and description
        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", ws.id())
                        .session(ownerSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  Acme Studio  \",\"description\":\"  Engineering and Design  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Acme Studio"))
                .andExpect(jsonPath("$.description").value("Engineering and Design"));

        // Admin clears description (whitespace -> null) and uploads logo
        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", ws.id())
                        .session(adminSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Acme Studio\",\"description\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").isEmpty());

        MockMultipartFile firstLogo = new MockMultipartFile(
                "file",
                "logo.png",
                "image/png",
                createImageBytes(96, 96, "png")
        );
        mockMvc.perform(multipart("/api/v1/workspaces/{id}/logo", ws.id())
                        .file(firstLogo)
                        .session(adminSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl").value(containsString("/api/v1/workspaces/" + ws.id() + "/logo?v=")));

        UUID firstLogoId = workspaces.findById(ws.id()).orElseThrow().logoMediaId();
        assertThat(firstLogoId).isNotNull();
        assertThat(mediaAssets.count()).isEqualTo(1);

        // Member can view branding and fetch logo, but cannot modify
        mockMvc.perform(get("/api/v1/workspaces/{id}/logo", ws.id()).session(memberSession))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", ws.id())
                        .session(memberSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hacked\",\"description\":\"Nope\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(multipart("/api/v1/workspaces/{id}/logo", ws.id())
                        .file(firstLogo)
                        .session(memberSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/workspaces/{id}/logo", ws.id())
                        .session(memberSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isForbidden());

        // Outsider gets 404 everywhere
        mockMvc.perform(get("/api/v1/workspaces/{id}/logo", ws.id()).session(outsiderSession))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", ws.id())
                        .session(outsiderSession)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Steal\",\"description\":\"Nope\"}"))
                .andExpect(status().isNotFound());

        // Replace logo -> deletes previous media_assets row
        MockMultipartFile secondLogo = new MockMultipartFile(
                "file",
                "logo.jpg",
                "image/jpeg",
                createImageBytes(96, 96, "jpg")
        );
        mockMvc.perform(multipart("/api/v1/workspaces/{id}/logo", ws.id())
                        .file(secondLogo)
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());

        UUID secondLogoId = workspaces.findById(ws.id()).orElseThrow().logoMediaId();
        assertThat(secondLogoId).isNotNull().isNotEqualTo(firstLogoId);
        assertThat(mediaAssets.findById(firstLogoId)).isEmpty();
        assertThat(mediaAssets.count()).isEqualTo(1);

        // Remove logo -> deletes media asset row and GET /logo returns 404
        mockMvc.perform(delete("/api/v1/workspaces/{id}/logo", ws.id())
                        .session(ownerSession)
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl").isEmpty());

        assertThat(mediaAssets.count()).isZero();
        mockMvc.perform(get("/api/v1/workspaces/{id}/logo", ws.id()).session(ownerSession))
                .andExpect(status().isNotFound());
    }

    @Test
    void validatesBrandingFieldsAndRejectsInvalidLogoFiles() throws Exception {
        UserAccount owner = createUser("val-owner@example.com", "Owner");
        Workspace ws = workspaces.save(Workspace.create("Valid WS", owner.id()));
        memberships.save(WorkspaceMembership.create(ws.id(), owner.id(), WorkspaceRole.OWNER));
        MockHttpSession session = login("val-owner@example.com");

        // Description > 500 chars
        String tooLongDesc = "d".repeat(501);
        mockMvc.perform(patch("/api/v1/workspaces/{id}/branding", ws.id())
                        .session(session)
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valid WS\",\"description\":\"" + tooLongDesc + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // Spoofed SVG upload
        MockMultipartFile svg = new MockMultipartFile(
                "file",
                "evil.png",
                "image/png",
                "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/workspaces/{id}/logo", ws.id())
                        .file(svg)
                        .session(session)
                        .with(csrf().asHeader()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_MEDIA"));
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
        g.setColor(new Color(16, 185, 129));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return baos.toByteArray();
    }
}
