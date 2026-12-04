"use client";

import * as React from "react";
import {
  Camera,
  CheckCircle2,
  Loader2,
  Mail,
  Trash2,
  User as UserIcon,
} from "lucide-react";
import { ProtectedRoute, useAuth } from "@/lib/auth/auth-context";
import { AppShell } from "@/components/shell/app-shell";
import { UserAvatar } from "@/components/ui/user-avatar";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { profileApi, ApiError } from "@/lib/api/client";
import { validateImageFile } from "@/lib/media/image-validation";

function ProfilePageContent() {
  const { user, updateUser } = useAuth();
  const [displayName, setDisplayName] = React.useState(user?.displayName || "");
  const [savingProfile, setSavingProfile] = React.useState(false);
  const [uploadingAvatar, setUploadingAvatar] = React.useState(false);
  const [removingAvatar, setRemovingAvatar] = React.useState(false);
  const [confirmRemoveOpen, setConfirmRemoveOpen] = React.useState(false);
  const [error, setError] = React.useState<string | null>(null);
  const [success, setSuccess] = React.useState<string | null>(null);

  const fileInputRef = React.useRef<HTMLInputElement | null>(null);

  React.useEffect(() => {
    if (user?.displayName !== undefined) {
      setDisplayName(user.displayName);
    }
  }, [user?.displayName]);

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);

    const trimmed = displayName.trim();
    if (trimmed.length < 2 || trimmed.length > 100) {
      setError("Display name must be between 2 and 100 characters.");
      return;
    }

    setSavingProfile(true);
    try {
      const updated = await profileApi.update({ displayName: trimmed });
      updateUser(updated);
      setDisplayName(updated.displayName);
      setSuccess("Profile updated.");
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message || "Failed to update profile.");
      } else {
        setError("An unexpected error occurred while updating your profile.");
      }
    } finally {
      setSavingProfile(false);
    }
  };

  const handleAvatarSelected = async (
    e: React.ChangeEvent<HTMLInputElement>
  ) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;

    setError(null);
    setSuccess(null);

    const validationError = validateImageFile(file);
    if (validationError) {
      setError(validationError);
      return;
    }

    setUploadingAvatar(true);
    try {
      const updated = await profileApi.uploadAvatar(file);
      updateUser(updated);
      setConfirmRemoveOpen(false);
      setSuccess("Profile photo updated.");
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message || "Failed to upload profile photo.");
      } else {
        setError("An unexpected error occurred while uploading your photo.");
      }
    } finally {
      setUploadingAvatar(false);
    }
  };

  const handleRemoveAvatar = async () => {
    setError(null);
    setSuccess(null);
    setRemovingAvatar(true);
    try {
      const updated = await profileApi.removeAvatar();
      updateUser(updated);
      setConfirmRemoveOpen(false);
      setSuccess("Profile photo removed.");
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message || "Failed to remove profile photo.");
      } else {
        setError("Failed to remove profile photo.");
      }
    } finally {
      setRemovingAvatar(false);
    }
  };

  return (
    <AppShell>
      <div className="mx-auto max-w-3xl space-y-6">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">
            Profile & Account
          </h1>
          <p className="text-sm text-muted-foreground">
            Manage how your name and avatar appear across workspaces, comments,
            and activity feeds.
          </p>
        </div>

        {error && (
          <div
            role="alert"
            className="rounded-lg border border-destructive/40 bg-destructive/10 px-4 py-3 text-sm text-destructive"
          >
            {error}
          </div>
        )}

        {success && (
          <div
            role="status"
            className="flex items-center gap-2 rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-700 dark:text-emerald-300"
          >
            <CheckCircle2 className="h-4 w-4 shrink-0" />
            <span>{success}</span>
          </div>
        )}

        <Card>
          <CardHeader>
            <CardTitle className="text-base">Profile Photo</CardTitle>
            <CardDescription>
              Upload a JPEG, PNG, or WebP image up to 2 MB. Uploaded photos are
              automatically resized and stripped of metadata.
            </CardDescription>
          </CardHeader>
          <CardContent className="flex flex-col gap-5 sm:flex-row sm:items-center sm:justify-between">
            <div className="flex items-center gap-4">
              <UserAvatar
                name={displayName || user?.displayName}
                avatarUrl={user?.avatarUrl}
                size="xl"
              />
              <div className="space-y-1">
                <p className="text-sm font-medium">
                  {user?.displayName || "Account"}
                </p>
                <p className="text-xs text-muted-foreground">
                  {user?.avatarUrl
                    ? "Custom photo active"
                    : "Using initials fallback"}
                </p>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/jpeg,image/png,image/webp"
                onChange={handleAvatarSelected}
                aria-label="Upload profile photo"
                className="sr-only"
              />
              <Button
                type="button"
                variant="outline"
                disabled={uploadingAvatar || removingAvatar}
                onClick={() => fileInputRef.current?.click()}
              >
                {uploadingAvatar ? (
                  <Loader2 className="mr-2 h-4 w-4 animate-spin" />
                ) : (
                  <Camera className="mr-2 h-4 w-4" />
                )}
                {user?.avatarUrl ? "Change Photo" : "Upload Photo"}
              </Button>

              {user?.avatarUrl && !confirmRemoveOpen && (
                <Button
                  type="button"
                  variant="ghost"
                  className="text-destructive hover:text-destructive"
                  disabled={uploadingAvatar || removingAvatar}
                  onClick={() => setConfirmRemoveOpen(true)}
                >
                  <Trash2 className="mr-2 h-4 w-4" />
                  Remove
                </Button>
              )}

              {user?.avatarUrl && confirmRemoveOpen && (
                <div className="flex items-center gap-2">
                  <Button
                    type="button"
                    variant="destructive"
                    size="sm"
                    disabled={removingAvatar}
                    onClick={handleRemoveAvatar}
                  >
                    {removingAvatar && (
                      <Loader2 className="mr-1.5 h-3.5 w-3.5 animate-spin" />
                    )}
                    Confirm Remove
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    disabled={removingAvatar}
                    onClick={() => setConfirmRemoveOpen(false)}
                  >
                    Cancel
                  </Button>
                </div>
              )}
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle className="text-base">Personal Details</CardTitle>
            <CardDescription>
              Update your display name. Your registered email address is
              read-only.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={handleSaveProfile} className="space-y-4">
              <div className="space-y-1.5">
                <label
                  htmlFor="profile-display-name"
                  className="flex items-center gap-1.5 text-sm font-medium"
                >
                  <UserIcon className="h-3.5 w-3.5 text-muted-foreground" />
                  Display Name
                </label>
                <Input
                  id="profile-display-name"
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  maxLength={100}
                  placeholder="Enter your name"
                  required
                />
                <p className="text-xs text-muted-foreground">
                  Between 2 and 100 characters.
                </p>
              </div>

              <div className="space-y-1.5">
                <label
                  htmlFor="profile-email"
                  className="flex items-center gap-1.5 text-sm font-medium"
                >
                  <Mail className="h-3.5 w-3.5 text-muted-foreground" />
                  Email Address
                </label>
                <Input
                  id="profile-email"
                  value={user?.email || ""}
                  disabled
                  readOnly
                />
                <p className="text-xs text-muted-foreground">
                  Email address is bound to your account credentials and cannot
                  be changed.
                </p>
              </div>

              <div className="flex justify-end pt-2">
                <Button type="submit" disabled={savingProfile}>
                  {savingProfile && (
                    <Loader2 className="mr-2 h-4 w-4 animate-spin" />
                  )}
                  Save Profile
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>
      </div>
    </AppShell>
  );
}

export default function ProfilePage() {
  return (
    <ProtectedRoute>
      <ProfilePageContent />
    </ProtectedRoute>
  );
}
