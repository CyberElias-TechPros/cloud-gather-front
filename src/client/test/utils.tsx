import React from "react";
import { render, type RenderOptions, type RenderResult } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { AuthProvider } from "@/contexts/AuthContext";

/** Query client with retries and background refetching disabled for determinism. */
export const createTestQueryClient = () =>
  new QueryClient({
    defaultOptions: {
      queries: { retry: false, gcTime: 0, staleTime: 0, refetchOnWindowFocus: false },
      mutations: { retry: false },
    },
    logger: undefined,
  } as ConstructorParameters<typeof QueryClient>[0]);

interface ProvidersProps {
  children: React.ReactNode;
  route?: string;
  queryClient?: QueryClient;
}

/**
 * Mirrors the provider stack from src/client/components/providers.tsx so
 * components render exactly as they do in the running app.
 */
export const AppProviders: React.FC<ProvidersProps> = ({ children, queryClient }) => (
  <QueryClientProvider client={queryClient ?? createTestQueryClient()}>
    <AuthProvider>{children}</AuthProvider>
  </QueryClientProvider>
);

/** `render` with the app's providers already wrapped around the tree. */
export function renderWithProviders(
  ui: React.ReactElement,
  options: Omit<RenderOptions, "wrapper"> & { route?: string; queryClient?: QueryClient } = {},
): RenderResult {
  const { queryClient, ...rest } = options;
  return render(ui, {
    wrapper: ({ children }) => (
      <AppProviders queryClient={queryClient}>
        {children}
      </AppProviders>
    ),
    ...rest,
  });
}
