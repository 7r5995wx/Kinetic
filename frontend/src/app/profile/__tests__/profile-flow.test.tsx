import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import ProfilePage from "../page";
import { AuthProvider } from "@/lib/auth/auth-context";
import { ToastProvider } from "@/components/ui/toast";
import { authApi, profileApi, workspaceApi } from "@/lib/api/client";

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
    profileApi: {
      get: vi.fn(),
      update: vi.fn(),
      uploadAvatar: vi.fn(),
      removeAvatar: vi.fn(),
    },
    workspaceApi: {
      list: vi.fn().mockResolvedValue([]),
    },
    clearCsrfTokenCache: vi.fn(),
    ApiError: MockApiError,
  };
});

describe("Profile Page Flow", () => {
  const baseUser = {
    id: "u-1",
    displayName: "Ada Lovelace",
    email: "ada@example.com",
    avatarUrl: null,
    createdAt: "2026-10-16T10:00:00Z",
  };

  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(authApi.me).mockResolvedValue(baseUser);
    vi.mocked(workspaceApi.list).mockResolvedValue([]);
  });

  it("renders user profile with initials fallback and read-only email", async () => {
    render(
      <AuthProvider>
        <ToastProvider>
          <ProfilePage />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByDisplayValue("Ada Lovelace")).toBeInTheDocument();
    });

    const emailInput = screen.getByLabelText(/email address/i) as HTMLInputElement;
    expect(emailInput.value).toBe("ada@example.com");
    expect(emailInput.disabled).toBe(true);
    expect(screen.getByText(/using initials fallback/i)).toBeInTheDocument();
    expect(screen.getAllByText("AL").length).toBeGreaterThan(0);
  });

  it("updates display name and validates client-side length", async () => {
    vi.mocked(profileApi.update).mockResolvedValueOnce({
      ...baseUser,
      displayName: "Augusta Ada",
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <ProfilePage />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByDisplayValue("Ada Lovelace")).toBeInTheDocument();
    });

    const nameInput = screen.getByLabelText(/display name/i);
    fireEvent.change(nameInput, { target: { value: "A" } });
    fireEvent.click(screen.getByRole("button", { name: /save profile/i }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(/display name must be between 2 and 100 characters/i);
    expect(profileApi.update).not.toHaveBeenCalled();

    fireEvent.change(nameInput, { target: { value: "Augusta Ada" } });
    fireEvent.click(screen.getByRole("button", { name: /save profile/i }));

    await waitFor(() => {
      expect(profileApi.update).toHaveBeenCalledWith({
        displayName: "Augusta Ada",
      });
      expect(screen.getByText(/profile updated\./i)).toBeInTheDocument();
      expect(screen.getByDisplayValue("Augusta Ada")).toBeInTheDocument();
    });
  });

  it("validates, uploads, replaces, and removes user avatar with confirmation", async () => {
    vi.mocked(profileApi.uploadAvatar).mockResolvedValueOnce({
      ...baseUser,
      avatarUrl: "/api/v1/media/avatars/media-1",
    });
    vi.mocked(profileApi.removeAvatar).mockResolvedValueOnce({
      ...baseUser,
      avatarUrl: null,
    });

    render(
      <AuthProvider>
        <ToastProvider>
          <ProfilePage />
        </ToastProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByLabelText(/upload profile photo/i)).toBeInTheDocument();
    });

    const fileInput = screen.getByLabelText(
      /upload profile photo/i
    ) as HTMLInputElement;

    // Invalid SVG rejected before API call
    const invalidSvg = new File(["<svg/>"], "bad.svg", {
      type: "image/svg+xml",
    });
    fireEvent.change(fileInput, { target: { files: [invalidSvg] } });
    expect(
      await screen.findByText(/please choose a jpeg, png, or webp image file/i)
    ).toBeInTheDocument();
    expect(profileApi.uploadAvatar).not.toHaveBeenCalled();

    // Valid PNG upload succeeds
    const validPng = new File([new Uint8Array([137, 80, 78, 71])], "pic.png", {
      type: "image/png",
    });
    fireEvent.change(fileInput, { target: { files: [validPng] } });

    await waitFor(() => {
      expect(profileApi.uploadAvatar).toHaveBeenCalledWith(validPng);
      expect(screen.getByText(/profile photo updated\./i)).toBeInTheDocument();
      expect(
        screen.getAllByAltText(/ada lovelace avatar/i).length
      ).toBeGreaterThan(0);
    });

    // Two-step removal
    fireEvent.click(screen.getByRole("button", { name: /^remove$/i }));
    fireEvent.click(screen.getByRole("button", { name: /confirm remove/i }));

    await waitFor(() => {
      expect(profileApi.removeAvatar).toHaveBeenCalled();
      expect(screen.getByText(/profile photo removed\./i)).toBeInTheDocument();
      expect(screen.getByText(/using initials fallback/i)).toBeInTheDocument();
    });
  });
});
