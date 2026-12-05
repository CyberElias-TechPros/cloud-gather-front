"use client";

import React from "react";
import { Navigate, useLocation } from "@/lib/navigation";
import { useAuth } from "@/contexts/AuthContext";
import { LogoMark } from "@/components/brand/Logo";
import { siteConfig } from "@/lib/site";

interface ProtectedRouteProps {
  children: React.ReactNode;
  redirectTo?: string;
  /** The server already verified the session for this request. */
  initialAuthenticated?: boolean;
}

/**
 * Gate for authenticated areas. While the session is being restored we show a
 * branded splash rather than flashing the login page; after login the user is
 * returned to the page they originally requested via location.state.
 */
const ProtectedRoute: React.FC<ProtectedRouteProps> = ({ children, redirectTo = "/login", initialAuthenticated = false }) => {
  const { user, loading } = useAuth();
  const location = useLocation();

  // Server-verified: render immediately, then fall back to the normal gate if the
  // session turns out to be gone (the context clears the user on a 401).
  if (initialAuthenticated && (loading || user)) return <>{children}</>;

  if (loading) {
    return (
      <div className="flex h-screen flex-col items-center justify-center gap-4" role="status" aria-live="polite">
        <LogoMark className="h-10 w-10 animate-pulse" />
        <span className="sr-only">Loading {siteConfig.name}…</span>
      </div>
    );
  }

  if (!user) {
    return <Navigate to={redirectTo} replace state={{ from: location.pathname + location.search }} />;
  }

  return <>{children}</>;
};

export default ProtectedRoute;
