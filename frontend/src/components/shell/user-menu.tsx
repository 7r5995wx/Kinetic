"use client";

import * as React from "react";
import Link from "next/link";
import { LogOut, User } from "lucide-react";
import { UserAvatar } from "@/components/ui/user-avatar";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useAuth } from "@/lib/auth/auth-context";
import { UserResponse } from "@/types/api";

interface UserMenuProps {
  user?: UserResponse | null;
}

export function UserMenu({ user: propUser }: UserMenuProps = {}) {
  const { user: authUser, logout } = useAuth();
  const user = propUser !== undefined ? propUser : authUser;

  const displayName = user?.displayName || "Guest";
  const email = user?.email || "anonymous@kinetic.local";

  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        className="flex items-center gap-2 rounded-full focus:outline-none focus:ring-2 focus:ring-ring"
        aria-label="Open user menu"
      >
        <UserAvatar
          name={displayName}
          avatarUrl={user?.avatarUrl}
          size="md"
          className="h-8 w-8 transition-transform hover:scale-105"
        />
      </DropdownMenuTrigger>

      <DropdownMenuContent className="w-56" align="end">
        <DropdownMenuLabel className="font-normal">
          <div className="flex items-center gap-2.5">
            <UserAvatar
              name={displayName}
              avatarUrl={user?.avatarUrl}
              size="sm"
            />
            <div className="flex flex-col space-y-1 min-w-0">
              <p className="text-xs font-semibold leading-none truncate">
                {displayName}
              </p>
              <p className="text-[11px] leading-none text-muted-foreground truncate">
                {email}
              </p>
            </div>
          </div>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuItem asChild>
          <Link
            href="/profile"
            className="flex items-center gap-2 cursor-pointer text-xs"
          >
            <User className="h-4 w-4" />
            <span>Profile & Account</span>
          </Link>
        </DropdownMenuItem>
        <DropdownMenuSeparator />
        <DropdownMenuItem
          onClick={() => logout()}
          className="flex items-center gap-2 cursor-pointer text-xs text-destructive focus:text-destructive"
        >
          <LogOut className="h-4 w-4" />
          <span>Log out</span>
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
