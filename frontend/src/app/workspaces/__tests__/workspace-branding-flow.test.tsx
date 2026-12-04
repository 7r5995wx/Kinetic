import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import WorkspaceSettingsPage from "../[workspaceId]/settings/page";
import { UserAvatar } from "@/components/ui/user-avatar";
import { WorkspaceLogo } from "@/components/ui/workspace-logo";
import { AuthProvider } from "@/lib/auth/auth-context";
import { ToastProvider } from "@/components/ui/toast";
import { authApi, invitationApi, workspaceApi } from "@/lib/api/client";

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
      me: vi.fn(),
      login: vi.fn(),
      register: vi.fn(),
      logout: vi.fn(),
    },
    workspaceApi: {
      list: vi.fn().mockResolvedValue([]),
      get: vi.fn(),
      create: vi.fn(),
      update: vi.fn(),
      updateBranding: vi.fn(),
      uploadLogo: vi.fn(),
      removeLogo: vi.fn(),
      members: vi.fn(),
      addMember: vi.fn(),
      changeMemberRole: vi.fn(),
      removeMember: vi.fn(),
    },
    invitationApi: {
      list: vi.fn().mockResolvedValue([]),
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

describe("Workspace Branding & Media Fallback Flows", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(authApi.me).mockResolvedValue({
      id: "u-1",
      displayName: "Ada Lovelace",
      email: "ada@example.com",
      avatarUrl: "/api/v1/media/avatars/ava-1",
      createdAt: "2026-10-16T10:00:00Z",
    });
    vi.mocked(workspaceApi.list).mockResolvedValue([]);
    vi.mocked(invitationApi.list).mockResolvedValue([]);
  });

  it("allows OWNER/ADMIN to update workspace branding and upload/remove logo", async () => {
    const initialWs = {
      id: "ws-1",
      name: "Acme Core",
      description: "Initial description",
      logoUrl: null,
      createdBy: "u-1",
      createdAt: "2026-10-16T10:00:00Z",
    };

    vi.mocked(workspaceApi.get).mockResolvedValueOnce(initialWs);
    vi.mocked(workspaceApi.members).mockResolvedValueOnce([
      {
        userId: "u-1",
        displayName: "Ada Lovelace",
        avatarUrl: "/api/v1/media/avatars/ava-1",
        role: "OWNER",
      },
    ]);
    vi.mocked(workspaceApi.updateBranding).mockResolvedValueOnce({
      ...initialWs,
      name: "Acme Studio",
      description: "Product and Engineering",
    });
    vi.mocked(workspaceApi.uploadLogo).mockResolvedValueOnce({
      ...initialWs,
      name: "Acme Studio",
      description: "Product and Engineering",
      logoUrl: "/api/v1/workspaces/ws-1/logo?v=logo-1",
    });
    vi.mocked(workspaceApi.removeLogo).mockResolvedValueOnce({
      ...initialWs,
      name: "Acme Studio",
      description: "Product and Engineering",
      logoUrl: null,
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <WorkspaceSettingsPage params={{ workspaceId: "ws-1" }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByDisplayValue("Acme Core")).toBeInTheDocument();
      expect(screen.getByText("Ada Lovelace")).toBeInTheDocument();
    });

    fireEvent.change(screen.getByLabelText(/workspace name/i), {
      target: { value: "Acme Studio" },
    });
    fireEvent.change(screen.getByLabelText(/description/i), {
      target: { value: "Product and Engineering" },
    });
    fireEvent.click(screen.getByRole("button", { name: /save branding/i }));

    await waitFor(() => {
      expect(workspaceApi.updateBranding).toHaveBeenCalledWith("ws-1", {
        name: "Acme Studio",
        description: "Product and Engineering",
      });
    });

    const logoInput = screen.getByLabelText(/upload workspace logo/i);
    const pngFile = new File([new Uint8Array([137, 80, 78, 71])], "logo.png", {
      type: "image/png",
    });
    fireEvent.change(logoInput, { target: { files: [pngFile] } });

    await waitFor(() => {
      expect(workspaceApi.uploadLogo).toHaveBeenCalledWith("ws-1", pngFile);
      expect(screen.getByAltText(/acme studio logo/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: /remove logo/i }));
    fireEvent.click(screen.getByRole("button", { name: /confirm remove/i }));

    await waitFor(() => {
      expect(workspaceApi.removeLogo).toHaveBeenCalledWith("ws-1");
      expect(screen.queryByAltText(/acme studio logo/i)).not.toBeInTheDocument();
    });
  });

  it("renders read-only branding state for standard MEMBER users", async () => {
    vi.mocked(workspaceApi.get).mockResolvedValueOnce({
      id: "ws-1",
      name: "ReadOnly Team",
      description: "Member view only",
      logoUrl: null,
      createdBy: "u-owner",
      createdAt: "2026-10-16T10:00:00Z",
    });
    vi.mocked(workspaceApi.members).mockResolvedValueOnce([
      { userId: "u-owner", displayName: "Owner", role: "OWNER" },
      { userId: "u-1", displayName: "Ada Lovelace", role: "MEMBER" },
    ]);

    render(
      <AuthProvider>
        <ToastProvider>
          <WorkspaceSettingsPage params={{ workspaceId: "ws-1" }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(
        screen.getByText(/only workspace owners and admins can edit/i)
      ).toBeInTheDocument();
    });

    expect(
      (screen.getByLabelText(/workspace name/i) as HTMLInputElement).disabled
    ).toBe(true);
    expect(
      screen.queryByRole("button", { name: /save branding/i })
    ).not.toBeInTheDocument();
  });

  it("falls back to initials cleanly if UserAvatar or WorkspaceLogo image fails to load", () => {
    render(
      <div>
        <UserAvatar name="Grace Hopper" avatarUrl="/broken-avatar.png" />
        <WorkspaceLogo name="Design Ops" logoUrl="/broken-logo.png" />
      </div>
    );

    const avatarImg = screen.getByAltText("Grace Hopper avatar");
    const logoImg = screen.getByAltText("Design Ops logo");

    fireEvent.error(avatarImg);
    fireEvent.error(logoImg);

    expect(screen.getByText("GH")).toBeInTheDocument();
    expect(screen.getByText("DO")).toBeInTheDocument();
  });
});
