/**
 * Validates a redirect target from URL query parameters and rejects external,
 * protocol-relative, backslash, or malformed URLs to prevent open redirects.
 */
export function getSafeRedirectPath(
  rawRedirect: string | null | undefined,
  fallback = "/dashboard"
): string {
  if (!rawRedirect) {
    return fallback;
  }

  const trimmed = rawRedirect.trim();
  if (
    !trimmed.startsWith("/") ||
    trimmed.startsWith("//") ||
    trimmed.startsWith("/\\")
  ) {
    return fallback;
  }

  if (/[\u0000-\u001f\u007f\\]/.test(trimmed)) {
    return fallback;
  }

  try {
    const base = "https://kinetic.local";
    const parsed = new URL(trimmed, base);
    if (parsed.origin !== base || !parsed.pathname.startsWith("/") || parsed.pathname.startsWith("//")) {
      return fallback;
    }
    const safePath = `${parsed.pathname}${parsed.search}${parsed.hash}`;
    if (parsed.pathname === "/login" || parsed.pathname === "/register") {
      return fallback;
    }
    return safePath;
  } catch {
    return fallback;
  }
}
