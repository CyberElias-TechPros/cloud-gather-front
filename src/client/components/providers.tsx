"use client";

/**
 * Client-side application shell: theme, data cache, authentication and toasts.
 * Shared by the marketing layout and the authenticated workspace layout so both
 * trees behave identically after hydration.
 */
import React from "react";
import { ThemeProvider } from "next-themes";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { AuthProvider } from "@/contexts/AuthContext";
import { Toaster } from "@/components/ui/sonner";
import { ErrorBoundary } from "@/components/common/ErrorBoundary";

/** Report unexpected runtime errors without leaking credentials or tokens. */
function installGlobalErrorReporting(): void {
  window.addEventListener("error", (event) => console.error("[global]", event.message));
  window.addEventListener("unhandledrejection", (event) => console.error("[global:unhandledrejection]", event.reason));
}

function makeQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: 2,
        retryDelay: (attemptIndex) => Math.min(1000 * 2 ** attemptIndex, 15000),
        staleTime: 60 * 1000,
        gcTime: 10 * 60 * 1000,
        refetchOnWindowFocus: false,
      },
      mutations: { retry: 0 },
    },
  });
}

let browserQueryClient: QueryClient | undefined;
function getQueryClient() {
  if (typeof window === "undefined") return makeQueryClient();
  return (browserQueryClient ??= makeQueryClient());
}

export const Providers: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [queryClient] = React.useState(getQueryClient);
  const [ready] = React.useState(() => {
    if (typeof window !== "undefined") installGlobalErrorReporting();
    return true;
  });

  if (!ready) return null;

  return (
    <ErrorBoundary>
      <ThemeProvider attribute="class" defaultTheme="system" enableSystem disableTransitionOnChange>
        <QueryClientProvider client={queryClient}>
          <AuthProvider>
            {children}
            <Toaster position="top-right" expand={false} richColors closeButton duration={4000} />
          </AuthProvider>
        </QueryClientProvider>
      </ThemeProvider>
    </ErrorBoundary>
  );
};
