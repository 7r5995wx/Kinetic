export const ACCEPTED_IMAGE_MIME_TYPES = [
  "image/jpeg",
  "image/png",
  "image/webp",
] as const;

export const MAX_IMAGE_SIZE_BYTES = 2 * 1024 * 1024;

export function validateImageFile(file: File): string | null {
  const mime = (file.type || "").toLowerCase();
  const name = (file.name || "").toLowerCase();
  const allowedByMime = ACCEPTED_IMAGE_MIME_TYPES.includes(
    mime as (typeof ACCEPTED_IMAGE_MIME_TYPES)[number]
  );
  const allowedByExtension = /\.(jpe?g|png|webp)$/i.test(name);

  if (!allowedByMime && !allowedByExtension) {
    return "Please choose a JPEG, PNG, or WebP image file.";
  }

  if (file.size === 0) {
    return "Selected file is empty.";
  }

  if (file.size > MAX_IMAGE_SIZE_BYTES) {
    return "Image size must be 2 MB or smaller.";
  }

  return null;
}

export function getInitials(name?: string | null, fallback = "?"): string {
  const trimmed = (name || "").trim();
  if (!trimmed) {
    return fallback;
  }
  const parts = trimmed.split(/\s+/).filter(Boolean);
  if (parts.length >= 2) {
    return (parts[0][0] + parts[1][0]).toUpperCase();
  }
  return trimmed.slice(0, 2).toUpperCase();
}
