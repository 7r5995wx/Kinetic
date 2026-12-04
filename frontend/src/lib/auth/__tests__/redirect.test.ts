import { describe, it, expect } from "vitest";
import { getSafeRedirectPath } from "../redirect";

describe("getSafeRedirectPath", () => {
  it("allows safe internal paths with query and hash", () => {
    expect(getSafeRedirectPath("/invitations/abc123")).toBe("/invitations/abc123");
    expect(getSafeRedirectPath("/workspaces/ws-1?tab=settings#invites")).toBe(
      "/workspaces/ws-1?tab=settings#invites"
    );
  });

  it("falls back to /dashboard for null, empty, or auth loop paths", () => {
    expect(getSafeRedirectPath(null)).toBe("/dashboard");
    expect(getSafeRedirectPath(undefined)).toBe("/dashboard");
    expect(getSafeRedirectPath("")).toBe("/dashboard");
    expect(getSafeRedirectPath("   ")).toBe("/dashboard");
    expect(getSafeRedirectPath("/login")).toBe("/dashboard");
    expect(getSafeRedirectPath("/register?redirect=/foo")).toBe("/dashboard");
  });

  it("blocks open redirect attempts", () => {
    expect(getSafeRedirectPath("https://evil.com")).toBe("/dashboard");
    expect(getSafeRedirectPath("http://evil.com/invitations/abc")).toBe("/dashboard");
    expect(getSafeRedirectPath("//evil.com")).toBe("/dashboard");
    expect(getSafeRedirectPath("///evil.com")).toBe("/dashboard");
    expect(getSafeRedirectPath("/\\evil.com")).toBe("/dashboard");
    expect(getSafeRedirectPath("\\evil.com")).toBe("/dashboard");
    expect(getSafeRedirectPath("javascript:alert(1)")).toBe("/dashboard");
    expect(getSafeRedirectPath("/invitations/abc\r\nLocation: https://evil.com")).toBe(
      "/dashboard"
    );
  });
});
