import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import InvitationAcceptancePage from "../[token]/page";
import { AuthProvider } from "@/lib/auth/auth-context";
import { ToastProvider } from "@/components/ui/toast";
import { authApi, invitationApi, ApiError } from "@/lib/api/client";
import { WorkspaceInvitationPublicView } from "@/types/api";

const mockPush = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({
    push: mockPush,
    replace: vi.fn(),
    prefetch: vi.fn(),
    back: vi.fn(),
    forward: vi.fn(),
    refresh: vi.fn(),
  }),
  usePathname: () => "/invitations/tok-123",
  useSearchParams: () => new URLSearchParams(),
}));

vi.mock("@/lib/api/client", () => {
  class MockApiError extends Error {
    status: number;
    code: string;
    constructor(error: { status: number; code: string; message: string }) {
      super(error.message);
      this.status = error.status;
      this.code = error.code;
    }
  }

  return {
    authApi: {
      csrf: vi.fn(),
      me: vi.fn(),
      login: vi.fn(),
      register: vi.fn(),
      logout: vi.fn().mockResolvedValue(undefined),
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

describe("Invitation Acceptance Flow", () => {
  const token = "a".repeat(64);

  const mockPublicInvitation: WorkspaceInvitationPublicView = {
    id: "inv-1",
    workspaceId: "ws-1",
    workspaceName: "Engineering Core",
    inviterName: "Ada Lovelace",
    email: "invited@example.com",
    role: "MEMBER",
    status: "PENDING",
    expiresAt: "2026-10-25T12:00:00Z",
  };

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("renders invitation details when valid and user is unauthenticated", async () => {
    vi.mocked(authApi.me).mockRejectedValueOnce(
      new ApiError({
        status: 401,
        code: "UNAUTHENTICATED",
        message: "Unauthorized",
        timestamp: "2026-10-19T03:00:00Z",
      })
    );
    vi.mocked(invitationApi.getPublic).mockResolvedValueOnce(mockPublicInvitation);

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Engineering Core")).toBeInTheDocument();
      expect(screen.getByText(/Ada Lovelace/)).toBeInTheDocument();
      expect(screen.getAllByText("invited@example.com").length).toBeGreaterThan(0);
      expect(screen.getByRole("link", { name: /Log In/i })).toBeInTheDocument();
      expect(screen.getByRole("link", { name: /Create Account/i })).toBeInTheDocument();
    });
  });

  it("allows authenticated user with matching email to accept invitation", async () => {
    vi.mocked(authApi.me).mockResolvedValueOnce({
      id: "u-invited",
      displayName: "Invited User",
      email: "invited@example.com",
      createdAt: "2026-10-18T10:00:00Z",
    });
    vi.mocked(invitationApi.getPublic).mockResolvedValueOnce(mockPublicInvitation);
    vi.mocked(invitationApi.accept).mockResolvedValueOnce({
      workspaceId: "ws-1",
      role: "MEMBER",
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Engineering Core")).toBeInTheDocument();
      expect(
        screen.getByRole("button", { name: /Accept Invitation/i })
      ).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: /Accept Invitation/i }));

    await waitFor(() => {
      expect(invitationApi.accept).toHaveBeenCalledWith(token);
      expect(mockPush).toHaveBeenCalledWith("/workspaces/ws-1");
    });
  });

  it("displays account mismatch warning when logged in with a different email", async () => {
    vi.mocked(authApi.me).mockResolvedValueOnce({
      id: "u-other",
      displayName: "Other User",
      email: "other@example.com",
      createdAt: "2026-10-18T10:00:00Z",
    });
    vi.mocked(invitationApi.getPublic).mockResolvedValueOnce(mockPublicInvitation);

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Account Mismatch")).toBeInTheDocument();
      expect(screen.getByText("other@example.com")).toBeInTheDocument();
      expect(
        screen.getByRole("button", { name: /Switch Account/i })
      ).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: /Switch Account/i }));

    await waitFor(() => {
      expect(authApi.logout).toHaveBeenCalled();
      expect(mockPush).toHaveBeenCalledWith(
        expect.stringContaining("/login?redirect=")
      );
    });
  });

  it("displays invalid invitation error when token is not found (404)", async () => {
    vi.mocked(authApi.me).mockRejectedValueOnce(
      new ApiError({
        status: 401,
        code: "UNAUTHENTICATED",
        message: "Unauthorized",
        timestamp: "2026-10-19T03:00:00Z",
      })
    );
    vi.mocked(invitationApi.getPublic).mockRejectedValueOnce(
      new ApiError({
        status: 404,
        code: "NOT_FOUND",
        message: "Invitation not found",
        timestamp: "2026-10-19T03:00:00Z",
      })
    );

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Invalid Invitation Link")).toBeInTheDocument();
      expect(
        screen.getByText(/This invitation link is invalid, has expired, or was revoked/i)
      ).toBeInTheDocument();
    });
  });

  it("displays rate limiting error when too many attempts are made (429)", async () => {
    vi.mocked(authApi.me).mockRejectedValueOnce(
      new ApiError({
        status: 401,
        code: "UNAUTHENTICATED",
        message: "Unauthorized",
        timestamp: "2026-10-19T03:00:00Z",
      })
    );
    vi.mocked(invitationApi.getPublic).mockRejectedValueOnce(
      new ApiError({
        status: 429,
        code: "RATE_LIMIT_EXCEEDED",
        message: "Too many verification attempts.",
        timestamp: "2026-10-19T03:00:00Z",
      })
    );

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Invalid Invitation Link")).toBeInTheDocument();
      expect(
        screen.getByText(/Too many verification attempts. Please wait a moment/i)
      ).toBeInTheDocument();
    });
  });

  it("displays expired status alert when invitation is EXPIRED", async () => {
    vi.mocked(authApi.me).mockResolvedValueOnce({
      id: "u-invited",
      displayName: "Invited User",
      email: "invited@example.com",
      createdAt: "2026-10-18T10:00:00Z",
    });
    vi.mocked(invitationApi.getPublic).mockResolvedValueOnce({
      ...mockPublicInvitation,
      status: "EXPIRED",
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Invitation Expired")).toBeInTheDocument();
    });
  });

  it("displays revoked status alert when invitation is REVOKED", async () => {
    vi.mocked(authApi.me).mockResolvedValueOnce({
      id: "u-invited",
      displayName: "Invited User",
      email: "invited@example.com",
      createdAt: "2026-10-18T10:00:00Z",
    });
    vi.mocked(invitationApi.getPublic).mockResolvedValueOnce({
      ...mockPublicInvitation,
      status: "REVOKED",
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Invitation Revoked")).toBeInTheDocument();
    });
  });

  it("displays already accepted alert when invitation is ACCEPTED", async () => {
    vi.mocked(authApi.me).mockResolvedValueOnce({
      id: "u-invited",
      displayName: "Invited User",
      email: "invited@example.com",
      createdAt: "2026-10-18T10:00:00Z",
    });
    vi.mocked(invitationApi.getPublic).mockResolvedValueOnce({
      ...mockPublicInvitation,
      status: "ACCEPTED",
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <InvitationAcceptancePage params={{ token }} />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText("Already Accepted")).toBeInTheDocument();
      expect(screen.getByRole("link", { name: /Open Workspace/i })).toBeInTheDocument();
    });
  });
});
