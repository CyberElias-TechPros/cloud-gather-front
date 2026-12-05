import React from "react";
import { redirect } from "next/navigation";
import { WorkspaceShell } from "@/components/layout/WorkspaceShell";
import { getSessionUser } from "@/server/auth/session";
import type { AppUser } from "@/contexts/AuthContext";

/**
 * Server guard + chrome for the workspace. The redirect happens on the server,
 * so no protected HTML is ever sent to anonymous visitors; the client-side
 * guard inside WorkspaceShell is the second line of defence.
 */
export async function protectedPage(children: React.ReactNode) {
  const user = await getSessionUser();
  if (!user) redirect("/login");
  return <WorkspaceShell user={user as unknown as AppUser}>{children}</WorkspaceShell>;
}

/**
 * Role gate for a nested admin segment. The chrome and the user come from the
 * parent `(app)` layout, so this only enforces authorization on the server — it
 * must not render a second WorkspaceShell.
 */
export async function adminGuard(children: React.ReactNode) {
  const user = await getSessionUser();
  if (!user) redirect("/login");
  if (user.role !== "admin") redirect("/dashboard");
  return <>{children}</>;
}
