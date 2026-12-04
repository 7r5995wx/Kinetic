"use client";

import * as React from "react";
import { Menu, Moon, Sun } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Breadcrumbs, BreadcrumbItem } from "@/components/shell/breadcrumbs";
import { UserMenu } from "@/components/shell/user-menu";
import { useTheme } from "@/components/theme-provider";
import { UserResponse } from "@/types/api";

interface TopNavProps {
  breadcrumbs?: BreadcrumbItem[];
  user?: UserResponse | null;
  mobileMenuOpen?: boolean;
  onOpenMobileMenu?: () => void;
}

export function TopNav({
  breadcrumbs,
  user,
  mobileMenuOpen = false,
  onOpenMobileMenu,
}: TopNavProps) {
  const { resolvedTheme, setTheme } = useTheme();

  return (
    <header className="sticky top-0 z-30 flex h-14 w-full items-center justify-between border-b bg-background/95 px-4 backdrop-blur supports-[backdrop-filter]:bg-background/60">
      <div className="flex items-center gap-3">
        <Button
          variant="ghost"
          size="icon"
          className="md:hidden h-10 w-10 text-muted-foreground"
          onClick={onOpenMobileMenu}
          aria-label="Open mobile navigation"
          aria-expanded={mobileMenuOpen}
          aria-controls="mobile-navigation-drawer"
        >
          <Menu className="h-4 w-4" />
        </Button>

        {breadcrumbs && breadcrumbs.length > 0 ? (
          <Breadcrumbs items={breadcrumbs} />
        ) : (
          <span className="font-semibold text-sm tracking-tight text-foreground">
            Kinetic
          </span>
        )}
      </div>

      <div className="flex items-center gap-2">
        {/* Theme toggle */}
        <Button
          variant="ghost"
          size="icon"
          className="h-9 w-9 text-muted-foreground hover:text-foreground"
          onClick={() => setTheme(resolvedTheme === "dark" ? "light" : "dark")}
          aria-label="Toggle theme"
        >
          {resolvedTheme === "dark" ? (
            <Sun className="h-4 w-4" />
          ) : (
            <Moon className="h-4 w-4" />
          )}
        </Button>

        {/* User profile dropdown */}
        <UserMenu user={user} />
      </div>
    </header>
  );
}
