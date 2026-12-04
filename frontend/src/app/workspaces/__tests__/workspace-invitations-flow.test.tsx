import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import WorkspaceSettingsPage from "../[workspaceId]/settings/page";
import { AuthProvider } from "@/lib/auth/auth-context";
import { ToastProvider } from "@/components/ui/toast";
import { workspaceApi, invitationApi, authApi, ApiError } from "@/lib/api/client";
import { WorkspaceInvitationAdminView } from "@/types/api";

vi.mock("@/lib/api/client", () => {
  class MockApiError extends Error {
    status: number;
    code: string;
    constructor(status: number, code: string, message: string) {
      super(message);
      this.status = status;
      this.code = code;
    }
  }

  return {
    authApi: {
      csrf: vi.fn(),
      me: vi.fn().mockResolvedValue({
        id: "u-1",
        displayName: "Ada Lovelace",
        email: "ada@example.com",
        createdAt: "2026-10-16T10:00:00Z",
      }),
      login: vi.fn(),
      register: vi.fn(),
      logout: vi.fn(),
    },
    workspaceApi: {
      list: vi.fn().mockResolvedValue([]),
      get: vi.fn(),
      create: vi.fn(),
      update: vi.fn(),
      members: vi.fn(),
      addMember: vi.fn(),
      changeMemberRole: vi.fn(),
      removeMember: vi.fn(),
    },
    invitationApi: {
      list: vi.fn(),
      create: vi.fn(),
      revoke: vi.fn(),
      resend: vi.fn(),
      getPublic: vi.fn(),
      accept: vi.fn(),
    },
    clearCsrfTokenCache: vi.fn(),
    ApiError: MockApiError,
  };
});

describe("Workspace Invitations Management Flow", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  const mockWorkspace = {
    id: "ws-1",
    name: "Engineering Core",
    createdBy: "u-1",
    createdAt: "2026-10-16T10:00:00Z",
  };

  const mockMembers = [
    { userId: "u-1", role: "OWNER" as const },
  ];

  const mockInvitations: WorkspaceInvitationAdminView[] = [
    {
      id: "inv-1",
      workspaceId: "ws-1",
      email: "colleague@example.com",
      role: "MEMBER",
      status: "PENDING",
      invitedBy: "u-1",
      inviterName: "Ada Lovelace",
      createdAt: "2026-10-18T10:00:00Z",
      expiresAt: "2026-10-25T10:00:00Z",
      acceptedAt: null,
      revokedAt: null,
    },
    {
      id: "inv-2",
      workspaceId: "ws-1",
      email: "designer@example.com",
      role: "ADMIN",
      status: "PENDING",
      invitedBy: "u-1",
      inviterName: "Ada Lovelace",
      createdAt: "2026-10-18T11:00:00Z",
      expiresAt: "2026-10-25T11:00:00Z",
      acceptedAt: null,
      revokedAt: null,
    },
  ];

  it("loads and displays pending invitations in workspace settings", async () => {
    vi.mocked(workspaceApi.get).mockResolvedValueOnce(mockWorkspace);
    vi.mocked(workspaceApi.members).mockResolvedValueOnce(mockMembers);
    vi.mocked(invitationApi.list).mockResolvedValueOnce(mockInvitations);

    render(
      <AuthProvider>
        <ToastProvider>
          <WorkspaceSettingsPage params={{ workspaceId: "ws-1" }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("colleague@example.com")).toBeInTheDocument();
      expect(screen.getByText("designer@example.com")).toBeInTheDocument();
      expect(screen.getByText("Pending Invitations")).toBeInTheDocument();
    });
  });

  it("sends a new email invitation from the dialog", async () => {
    vi.mocked(workspaceApi.get).mockResolvedValueOnce(mockWorkspace);
    vi.mocked(workspaceApi.members).mockResolvedValueOnce(mockMembers);
    vi.mocked(invitationApi.list).mockResolvedValueOnce([]);

    const newInvitation: WorkspaceInvitationAdminView = {
      id: "inv-new",
      workspaceId: "ws-1",
      email: "newinvitee@example.com",
      role: "MEMBER",
      status: "PENDING",
      invitedBy: "u-1",
      inviterName: "Ada Lovelace",
      createdAt: "2026-10-19T03:00:00Z",
      expiresAt: "2026-10-26T03:00:00Z",
      acceptedAt: null,
      revokedAt: null,
    };

    vi.mocked(invitationApi.create).mockResolvedValueOnce(newInvitation);

    render(
      <AuthProvider>
        <ToastProvider>
          <WorkspaceSettingsPage params={{ workspaceId: "ws-1" }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByRole("button", { name: /Invite by Email/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: /Invite by Email/i }));

    fireEvent.change(screen.getByLabelText(/Recipient email/i), {
      target: { value: "newinvitee@example.com" },
    });

    fireEvent.click(screen.getByRole("button", { name: /^Send Invitation$/i }));

    await waitFor(() => {
      expect(invitationApi.create).toHaveBeenCalledWith("ws-1", {
        email: "newinvitee@example.com",
        role: "MEMBER",
      });
      expect(screen.getByText("newinvitee@example.com")).toBeInTheDocument();
    });
  });

  it("resends an invitation email", async () => {
    vi.mocked(workspaceApi.get).mockResolvedValueOnce(mockWorkspace);
    vi.mocked(workspaceApi.members).mockResolvedValueOnce(mockMembers);
    vi.mocked(invitationApi.list).mockResolvedValueOnce([mockInvitations[0]]);

    const updatedInvitation: WorkspaceInvitationAdminView = {
      ...mockInvitations[0],
      expiresAt: "2026-10-26T12:00:00Z",
    };
    vi.mocked(invitationApi.resend).mockResolvedValueOnce(updatedInvitation);

    render(
      <AuthProvider>
        <ToastProvider>
          <WorkspaceSettingsPage params={{ workspaceId: "ws-1" }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("colleague@example.com")).toBeInTheDocument();
    });

    const resendBtn = screen.getByRole("button", { name: /Resend/i });
    fireEvent.click(resendBtn);

    await waitFor(() => {
      expect(invitationApi.resend).toHaveBeenCalledWith("ws-1", "inv-1");
    });
  });

  it("revokes a pending invitation", async () => {
    vi.mocked(workspaceApi.get).mockResolvedValueOnce(mockWorkspace);
    vi.mocked(workspaceApi.members).mockResolvedValueOnce(mockMembers);
    vi.mocked(invitationApi.list).mockResolvedValueOnce([mockInvitations[0]]);

    vi.mocked(invitationApi.revoke).mockResolvedValueOnce(undefined);

    render(
      <AuthProvider>
        <ToastProvider>
          <WorkspaceSettingsPage params={{ workspaceId: "ws-1" }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("colleague@example.com")).toBeInTheDocument();
    });

    const revokeBtn = screen.getByRole("button", { name: /Revoke/i });
    fireEvent.click(revokeBtn);

    await waitFor(() => {
      expect(invitationApi.revoke).toHaveBeenCalledWith("ws-1", "inv-1");
      expect(screen.getByText("REVOKED")).toBeInTheDocument();
      expect(screen.queryByRole("button", { name: /Revoke/i })).not.toBeInTheDocument();
    });
  });
});
