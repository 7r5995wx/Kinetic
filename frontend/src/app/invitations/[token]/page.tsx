"use client";

import * as React from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  CheckCircle2,
  AlertCircle,
  Clock,
  Mail,
  ShieldAlert,
  ArrowRight,
  LogOut,
  Building2,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Skeleton } from "@/components/ui/skeleton";
import { useToast } from "@/components/ui/toast";
import { useAuth } from "@/lib/auth/auth-context";
import { invitationApi, ApiError } from "@/lib/api/client";
import { WorkspaceInvitationPublicView } from "@/types/api";

export default function InvitationAcceptancePage({
  params,
}: {
  params: { token: string };
}) {
  const router = useRouter();
  const { user, loading: authLoading, logout } = useAuth();
  const isAuthenticated = !!user;
  const { toast } = useToast();

  const [invitation, setInvitation] =
    React.useState<WorkspaceInvitationPublicView | null>(null);
  const [loading, setLoading] = React.useState(true);
  const [error, setError] = React.useState<string | null>(null);
  const [accepting, setAccepting] = React.useState(false);

  const loadInvitation = React.useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await invitationApi.getPublic(params.token);
      setInvitation(data);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 404) {
          setError(
            "This invitation link is invalid, has expired, or was revoked."
          );
        } else if (err.status === 429) {
          setError("Too many verification attempts. Please wait a moment and try again.");
        } else {
          setError(err.message || "Failed to load invitation.");
        }
      } else {
        setError("Network error. Could not connect to Kinetic backend.");
      }
    } finally {
      setLoading(false);
    }
  }, [params.token]);

  React.useEffect(() => {
    loadInvitation();
  }, [loadInvitation]);

  const handleAccept = async () => {
    setAccepting(true);
    try {
      const res = await invitationApi.accept(params.token);
      toast({
        title: "Invitation Accepted",
        description: `You are now a ${res.role} in ${invitation?.workspaceName || "the workspace"}.`,
        type: "success",
      });
      router.push(`/workspaces/${res.workspaceId}`);
    } catch (err) {
      if (err instanceof ApiError) {
        toast({
          title: "Acceptance failed",
          description: err.message,
          type: "error",
        });
      } else {
        toast({
          title: "Error",
          description: "Could not accept invitation. Please try again.",
          type: "error",
        });
      }
    } finally {
      setAccepting(false);
    }
  };

  const handleSwitchAccount = async () => {
    await logout();
    router.push(`/login?redirect=${encodeURIComponent(`/invitations/${params.token}`)}`);
  };

  const isEmailMatching =
    user &&
    invitation &&
    user.email.toLowerCase() === invitation.email.toLowerCase();

  return (
    <div className="min-h-screen flex items-center justify-center p-4 bg-background">
      <Card className="w-full max-w-md shadow-lg border-border">
        <CardHeader className="text-center pb-4">
          <div className="mx-auto mb-3 flex h-12 w-12 items-center justify-center rounded-xl bg-primary/10 text-primary">
            <Mail className="h-6 w-6" />
          </div>
          <CardTitle className="text-xl sm:text-2xl font-bold tracking-tight text-foreground">
            Workspace Invitation
          </CardTitle>
          <CardDescription className="text-xs sm:text-sm">
            Collaborate on tasks, projects, and Kanban boards with Kinetic.
          </CardDescription>
        </CardHeader>

        <CardContent className="space-y-4">
          {loading || authLoading ? (
            <div className="space-y-3 py-2">
              <Skeleton className="h-5 w-3/4 mx-auto" />
              <Skeleton className="h-4 w-1/2 mx-auto" />
              <Skeleton className="h-24 w-full rounded-lg" />
            </div>
          ) : error ? (
            <Alert variant="destructive">
              <AlertCircle className="h-4 w-4" />
              <AlertTitle className="text-xs font-semibold">
                Invalid Invitation Link
              </AlertTitle>
              <AlertDescription className="text-xs mt-1">
                {error}
              </AlertDescription>
            </Alert>
          ) : invitation ? (
            <div className="space-y-4">
              {/* Invitation Summary Card */}
              <div className="rounded-lg border bg-muted/30 p-4 space-y-2 text-center">
                <div className="flex items-center justify-center gap-1.5 text-xs text-muted-foreground">
                  <Building2 className="h-3.5 w-3.5" />
                  <span>Workspace</span>
                </div>
                <div className="text-lg font-bold text-foreground">
                  {invitation.workspaceName}
                </div>
                <div className="text-xs text-muted-foreground">
                  <strong>{invitation.inviterName}</strong> invited you to join as
                  a{" "}
                  <Badge variant="outline" className="font-mono text-[10px] ml-1">
                    {invitation.role}
                  </Badge>
                </div>
                <div className="pt-1 text-[11px] text-muted-foreground">
                  Invited email:{" "}
                  <code className="font-mono text-foreground font-semibold">
                    {invitation.email}
                  </code>
                </div>
              </div>

              {/* Status Specific Alerts */}
              {invitation.status === "EXPIRED" && (
                <Alert variant="warning">
                  <Clock className="h-4 w-4" />
                  <AlertTitle className="text-xs font-semibold">
                    Invitation Expired
                  </AlertTitle>
                  <AlertDescription className="text-xs mt-1">
                    This invitation expired on{" "}
                    {new Date(invitation.expiresAt).toLocaleDateString()}. Please
                    request a new invitation from {invitation.inviterName}.
                  </AlertDescription>
                </Alert>
              )}

              {invitation.status === "REVOKED" && (
                <Alert variant="destructive">
                  <ShieldAlert className="h-4 w-4" />
                  <AlertTitle className="text-xs font-semibold">
                    Invitation Revoked
                  </AlertTitle>
                  <AlertDescription className="text-xs mt-1">
                    This invitation has been revoked by a workspace administrator.
                  </AlertDescription>
                </Alert>
              )}

              {invitation.status === "ACCEPTED" && (
                <Alert>
                  <CheckCircle2 className="h-4 w-4 text-emerald-500" />
                  <AlertTitle className="text-xs font-semibold">
                    Already Accepted
                  </AlertTitle>
                  <AlertDescription className="text-xs mt-1">
                    This invitation has already been accepted. You are a member of
                    this workspace.
                  </AlertDescription>
                </Alert>
              )}

              {/* Account Mismatch Warning */}
              {invitation.status === "PENDING" && isAuthenticated && !isEmailMatching && (
                <Alert variant="warning">
                  <ShieldAlert className="h-4 w-4" />
                  <AlertTitle className="text-xs font-semibold">
                    Account Mismatch
                  </AlertTitle>
                  <AlertDescription className="text-xs mt-1 space-y-1">
                    <p>
                      You are currently signed in as{" "}
                      <strong>{user?.email}</strong>.
                    </p>
                    <p>
                      This invitation was issued to{" "}
                      <strong>{invitation.email}</strong>. Please switch accounts to
                      accept this invitation.
                    </p>
                  </AlertDescription>
                </Alert>
              )}

              {/* Unauthenticated Prompt */}
              {invitation.status === "PENDING" && !isAuthenticated && (
                <div className="text-xs text-muted-foreground text-center space-y-1">
                  <p>
                    You need to log in or create an account with{" "}
                    <strong>{invitation.email}</strong> to accept.
                  </p>
                </div>
              )}
            </div>
          ) : null}
        </CardContent>

        <CardFooter className="flex flex-col gap-2 pt-2">
          {error ? (
            <Button variant="outline" className="w-full text-xs" asChild>
              <Link href="/dashboard">Return to Dashboard</Link>
            </Button>
          ) : invitation?.status === "ACCEPTED" ? (
            <Button className="w-full text-xs" asChild>
              <Link href={`/workspaces/${invitation.workspaceId}`}>
                Open Workspace
                <ArrowRight className="ml-1.5 h-3.5 w-3.5" />
              </Link>
            </Button>
          ) : invitation?.status === "PENDING" && isAuthenticated && isEmailMatching ? (
            <>
              <Button
                className="w-full text-xs"
                onClick={handleAccept}
                isLoading={accepting}
              >
                Accept Invitation
                <CheckCircle2 className="ml-1.5 h-3.5 w-3.5" />
              </Button>
              <Button
                variant="ghost"
                className="w-full text-xs text-muted-foreground"
                asChild
              >
                <Link href="/dashboard">Decline & Dashboard</Link>
              </Button>
            </>
          ) : invitation?.status === "PENDING" && isAuthenticated && !isEmailMatching ? (
            <>
              <Button
                variant="outline"
                className="w-full text-xs"
                onClick={handleSwitchAccount}
              >
                <LogOut className="mr-1.5 h-3.5 w-3.5" />
                Switch Account
              </Button>
              <Button
                variant="ghost"
                className="w-full text-xs text-muted-foreground"
                asChild
              >
                <Link href="/dashboard">Continue as {user?.email}</Link>
              </Button>
            </>
          ) : invitation?.status === "PENDING" && !isAuthenticated ? (
            <div className="grid grid-cols-2 gap-2 w-full">
              <Button variant="outline" className="w-full text-xs" asChild>
                <Link
                  href={`/login?redirect=${encodeURIComponent(
                    `/invitations/${params.token}`
                  )}`}
                >
                  Log In
                </Link>
              </Button>
              <Button className="w-full text-xs" asChild>
                <Link
                  href={`/register?redirect=${encodeURIComponent(
                    `/invitations/${params.token}`
                  )}`}
                >
                  Create Account
                </Link>
              </Button>
            </div>
          ) : (
            <Button variant="outline" className="w-full text-xs" asChild>
              <Link href="/dashboard">Return to Dashboard</Link>
            </Button>
          )}
        </CardFooter>
      </Card>
    </div>
  );
}
