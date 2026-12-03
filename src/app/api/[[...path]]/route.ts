/**
 * The entire CloudGather REST API, served by Next.js.
 *
 * Every existing `/api/*` endpoint is handled by the same router that used to
 * run on Cloudflare Workers, so clients, the Android app and the frontend keep
 * their URLs. The handler is runtime-agnostic; this file only adapts Next's
 * request/response types and guarantees migrations completed first.
 *
 *   /api/health, /api/config, /api/auth/*, /api/files/*, /api/uploads/*,
 *   /api/shares/*, /api/providers/*, /api/billing/*, /api/admin/*, /api/blog,
 *   /api/openapi.json, webhooks … everything under src/server/api/routes.
 */
import { handleRequest } from "@/server/api";
import { getEnv, runtimeReady } from "@/server/runtime";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

/** Long uploads/downloads and Stripe webhooks need the full body/stream. */
export const maxDuration = 300;

async function dispatch(request: Request, context: { params: Promise<{ path?: string[] }> }): Promise<Response> {
  await runtimeReady();

  const { path = [] } = await context.params;
  const incoming = new URL(request.url);
  // Rebuild a canonical URL so the router sees `/api/<segments>` regardless of
  // how the catch-all route was matched.
  const url = new URL(`/api${path.length ? `/${path.map((segment) => encodeURIComponent(segment)).join("/")}` : ""}${incoming.search}`, incoming.origin);

  const initialised: Promise<unknown>[] = [];
  const response = await handleRequest(
    new Request(url.toString(), {
      method: request.method,
      headers: request.headers,
      body: request.method === "GET" || request.method === "HEAD" ? undefined : request.body,
      // @ts-expect-error — required by Node's fetch for streamed request bodies.
      duplex: "half",
      redirect: "manual",
    }),
    getEnv(),
    { waitUntil: (promise) => initialised.push(promise) },
  );

  // Let fire-and-forget work finish; failures are already logged upstream.
  if (initialised.length) await Promise.allSettled(initialised);
  return response;
}

export const GET = dispatch;
export const POST = dispatch;
export const PUT = dispatch;
export const PATCH = dispatch;
export const DELETE = dispatch;
export const HEAD = dispatch;
export const OPTIONS = dispatch;
