import React, { Suspense } from "react";
import { AppLayout } from "@/components/layout/AppLayout";
import ProtectedRoute from "@/components/auth/ProtectedRoute";
import AdminRoute from "@/components/auth/AdminRoute";
import { AuthHydrator, type AppUser } from "@/contexts/AuthContext";
import { LogoMark } from "@/components/brand/Logo";

const RouteLoading: React.FC = () => (
  <div className="flex min-h-[60vh] items-center justify-center" role="status" aria-live="polite">
    <LogoMark className="h-9 w-9 animate-pulse" />
    <span className="sr-only">Loading…</span>
  </div>
);

/**
 * Client chrome shared by every workspace page.
 *
 * The server layout already resolved the session, so `user` lets the gates pass
 * on the very first render (no splash, no redirect flash) while AuthHydrator
 * hands the same user to the client auth context. If the session later expires
 * the API's 401 handling still signs the user out.
 */
export function WorkspaceShell({
  children,
  admin = false,
  user = null,
}: {
  children: React.ReactNode;
  admin?: boolean;
  user?: AppUser | null;
}) {
  return (
    <>
      <AuthHydrator user={user} />
      <ProtectedRoute initialAuthenticated={Boolean(user)}>
        <AppLayout>
          <Suspense fallback={<RouteLoading />}>
            {admin ? <AdminRoute initialAdmin={user?.role === "admin"}>{children}</AdminRoute> : children}
          </Suspense>
        </AppLayout>
      </ProtectedRoute>
    </>
  );
}

export { RouteLoading };
