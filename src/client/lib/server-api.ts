import "server-only";

/**
 * Server-side API access for metadata and server components.
 *
 * The public client only ever calls the relative `/api` base URL. When a server
 * component needs the same data (metadata, JSON-LD, first paint) it has no
 * browser origin, so it resolves the deployment's own origin from configuration
 * and calls the same router over loopback-free HTTP. Failures are swallowed by
 * callers — metadata must never break a page.
 */
const baseUrl = (process.env.APP_URL || process.env.NEXT_PUBLIC_SITE_URL || "http://localhost:8080").replace(/\/$/, "");

export async function apiGet<T>(path: string, init: { revalidate?: number; signal?: AbortSignal } = {}): Promise<T> {
  const response = await fetch(`${baseUrl}/api${path.startsWith("/") ? path : `/${path}`}`, {
    headers: { accept: "application/json" },
    cache: init.revalidate === 0 ? "no-store" : "force-cache",
    next: init.revalidate === 0 ? undefined : { revalidate: init.revalidate ?? 60 },
    signal: init.signal,
  });
  if (!response.ok) throw new Error(`API ${path} responded ${response.status}`);
  return (await response.json()) as T;
}
