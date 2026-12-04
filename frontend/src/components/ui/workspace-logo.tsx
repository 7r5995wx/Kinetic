"use client";

import * as React from "react";
import { Building2 } from "lucide-react";
import { cn } from "@/lib/utils";
import { getInitials } from "@/lib/media/image-validation";

type LogoSize = "xs" | "sm" | "md" | "lg" | "xl";

const SIZE_CLASSES: Record<LogoSize, string> = {
  xs: "h-5 w-5 rounded text-[9px]",
  sm: "h-7 w-7 rounded-md text-xs",
  md: "h-9 w-9 rounded-lg text-xs",
  lg: "h-12 w-12 rounded-xl text-sm",
  xl: "h-20 w-20 rounded-2xl text-xl",
};

interface WorkspaceLogoProps {
  name?: string | null;
  logoUrl?: string | null;
  size?: LogoSize;
  className?: string;
}

export function WorkspaceLogo({
  name,
  logoUrl,
  size = "md",
  className,
}: WorkspaceLogoProps) {
  const [imageError, setImageError] = React.useState(false);

  React.useEffect(() => {
    setImageError(false);
  }, [logoUrl]);

  const cleanName = name?.trim();
  const initials = cleanName ? getInitials(cleanName, "W") : null;
  const showImage = Boolean(logoUrl && !imageError);

  return (
    <span
      className={cn(
        "relative inline-flex shrink-0 items-center justify-center overflow-hidden border border-primary/20 bg-primary/10 font-semibold text-primary select-none",
        SIZE_CLASSES[size],
        className
      )}
    >
      {showImage ? (
        // eslint-disable-next-line @next/next/no-img-element
        <img
          src={logoUrl!}
          alt={`${cleanName || "Workspace"} logo`}
          className="h-full w-full object-cover"
          onError={() => setImageError(true)}
        />
      ) : initials ? (
        <span aria-hidden="true">{initials}</span>
      ) : (
        <Building2 className="h-4 w-4" aria-hidden="true" />
      )}
    </span>
  );
}
