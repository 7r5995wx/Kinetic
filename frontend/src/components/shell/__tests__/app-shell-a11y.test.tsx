import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import { AppShell } from "../app-shell";
import { AuthProvider } from "@/lib/auth/auth-context";
import { ThemeProvider } from "@/components/theme-provider";
import { authApi, workspaceApi } from "@/lib/api/client";

vi.mock("@/lib/api/client", () => ({
  authApi: {
    csrf: vi.fn(),
    me: vi.fn().mockResolvedValue({
      id: "u-1",
      displayName: "Ada Lovelace",
      email: "ada@example.com",
      avatarUrl: null,
      createdAt: "2026-10-16T10:00:00Z",
    }),
    login: vi.fn(),
    register: vi.fn(),
    logout: vi.fn(),
  },
  workspaceApi: {
    list: vi.fn().mockResolvedValue([
      {
        id: "ws-1",
        name: "Core Platform",
        description: null,
        logoUrl: null,
        createdBy: "u-1",
        createdAt: "2026-10-16T10:00:00Z",
      },
    ]),
  },
  clearCsrfTokenCache: vi.fn(),
  ApiError: class MockApiError extends Error {},
}));

describe("AppShell Accessibility & Navigation", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("opens and closes accessible mobile drawer dialog and exposes no dead search buttons", async () => {
    render(
      <ThemeProvider>
        <AuthProvider>
          <AppShell breadcrumbs={[{ label: "Dashboard" }]} currentWorkspaceId="ws-1">
            <h1>Dashboard Content</h1>
          </AppShell>
        </AuthProvider>
      </ThemeProvider>
    );

    const mobileTrigger = await screen.findByRole("button", {
      name: /open mobile navigation/i,
    });
    expect(mobileTrigger).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByText(/search tasks/i)).not.toBeInTheDocument();

    fireEvent.click(mobileTrigger);

    await waitFor(() => {
      expect(mobileTrigger).toHaveAttribute("aria-expanded", "true");
      const drawer = screen.getByRole("dialog", { name: /mobile navigation/i });
      expect(drawer).toHaveAttribute("aria-modal", "true");
    });

    fireEvent.keyDown(window, { key: "Escape" });

    await waitFor(() => {
      expect(
        screen.queryByRole("dialog", { name: /mobile navigation/i })
      ).not.toBeInTheDocument();
      expect(mobileTrigger).toHaveAttribute("aria-expanded", "false");
    });
  });

  it("marks theme toggle and user menu with accessible labels", async () => {
    render(
      <ThemeProvider>
        <AuthProvider>
          <AppShell breadcrumbs={[{ label: "Dashboard" }]}>
            <p>Ready</p>
          </AppShell>
        </AuthProvider>
      </ThemeProvider>
    );

    expect(
      await screen.findByRole("button", { name: /toggle theme/i })
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /open user menu/i })
    ).toBeInTheDocument();
    expect(workspaceApi.list).toHaveBeenCalledTimes(1);
    expect(authApi.me).toHaveBeenCalledTimes(1);
  });
});
