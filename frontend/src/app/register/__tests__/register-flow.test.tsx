import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import RegisterPage from "../page";
import { AuthProvider } from "@/lib/auth/auth-context";
import { authApi, ApiError } from "@/lib/api/client";

const mockReplace = vi.fn();
let mockSearchParams = new URLSearchParams();

vi.mock("next/navigation", () => ({
  useRouter: () => ({
    push: vi.fn(),
    replace: mockReplace,
    prefetch: vi.fn(),
    back: vi.fn(),
    forward: vi.fn(),
    refresh: vi.fn(),
  }),
  usePathname: () => "/register",
  useSearchParams: () => mockSearchParams,
}));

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
      me: vi.fn().mockRejectedValue(new MockApiError(401, "UNAUTHENTICATED", "Unauthorized")),
      login: vi.fn(),
      register: vi.fn(),
      logout: vi.fn(),
    },
    clearCsrfTokenCache: vi.fn(),
    ApiError: MockApiError,
  };
});

describe("RegisterPage Flow", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockSearchParams = new URLSearchParams();
  });

  it("renders registration form", () => {
    render(
      <AuthProvider>
        <RegisterPage />
      </AuthProvider>
    );

    expect(screen.getByLabelText(/full name/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/email address/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/password/i)).toBeInTheDocument();
  });

  it("validates client-side minimum password length", async () => {
    render(
      <AuthProvider>
        <RegisterPage />
      </AuthProvider>
    );

    fireEvent.change(screen.getByLabelText(/full name/i), {
      target: { value: "Ada Lovelace" },
    });
    fireEvent.change(screen.getByLabelText(/email address/i), {
      target: { value: "ada@example.com" },
    });
    fireEvent.change(screen.getByLabelText(/password/i), {
      target: { value: "short" },
    });
    fireEvent.click(screen.getByRole("button", { name: /create account/i }));

    expect(
      await screen.findByText(/password must be at least 12 characters/i)
    ).toBeInTheDocument();
    expect(authApi.register).not.toHaveBeenCalled();
  });

  it("handles duplicate email conflict (409)", async () => {
    vi.mocked(authApi.register).mockRejectedValueOnce(
      new (ApiError as any)(
        409,
        "EMAIL_ALREADY_REGISTERED",
        "Email is already in use"
      )
    );

    render(
      <AuthProvider>
        <RegisterPage />
      </AuthProvider>
    );

    fireEvent.change(screen.getByLabelText(/full name/i), {
      target: { value: "Ada Lovelace" },
    });
    fireEvent.change(screen.getByLabelText(/email address/i), {
      target: { value: "ada@example.com" },
    });
    fireEvent.change(screen.getByLabelText(/password/i), {
      target: { value: "strongpassword123" },
    });
    fireEvent.click(screen.getByRole("button", { name: /create account/i }));

    await waitFor(() => {
      expect(
        screen.getByText(/an account with this email address already exists/i)
      ).toBeInTheDocument();
    });
  });

  it("redirects to safe internal invitation path after successful registration", async () => {
    mockSearchParams = new URLSearchParams("redirect=/invitations/tok-abc");
    vi.mocked(authApi.register).mockResolvedValueOnce({
      id: "u-2",
      displayName: "Grace Hopper",
      email: "grace@example.com",
      createdAt: "2026-12-04T10:00:00Z",
    });

    render(
      <AuthProvider>
        <RegisterPage />
      </AuthProvider>
    );

    fireEvent.change(screen.getByLabelText(/full name/i), {
      target: { value: "Grace Hopper" },
    });
    fireEvent.change(screen.getByLabelText(/email address/i), {
      target: { value: "grace@example.com" },
    });
    fireEvent.change(screen.getByLabelText(/password/i), {
      target: { value: "strongpassword123" },
    });
    fireEvent.click(screen.getByRole("button", { name: /create account/i }));

    await waitFor(() => {
      expect(mockReplace).toHaveBeenCalledWith("/invitations/tok-abc");
    });
  });

  it("blocks external open redirect and falls back to /dashboard", async () => {
    mockSearchParams = new URLSearchParams("redirect=//evil.com/phish");
    vi.mocked(authApi.register).mockResolvedValueOnce({
      id: "u-3",
      displayName: "Ada Lovelace",
      email: "ada@example.com",
      createdAt: "2026-12-04T10:00:00Z",
    });

    render(
      <AuthProvider>
        <RegisterPage />
      </AuthProvider>
    );

    fireEvent.change(screen.getByLabelText(/full name/i), {
      target: { value: "Ada Lovelace" },
    });
    fireEvent.change(screen.getByLabelText(/email address/i), {
      target: { value: "ada@example.com" },
    });
    fireEvent.change(screen.getByLabelText(/password/i), {
      target: { value: "strongpassword123" },
    });
    fireEvent.click(screen.getByRole("button", { name: /create account/i }));

    await waitFor(() => {
      expect(mockReplace).toHaveBeenCalledWith("/dashboard");
    });
  });
});
