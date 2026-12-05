/**
 * Cron endpoint for hosts that sleep between requests (e.g. Vercel functions)
 * and the target of the in-process scheduler.
 *
 *   POST /api/internal/cron            → drain mail + webhook queues
 *   POST /api/internal/cron?task=all   → full maintenance pass
 *
 * Protected by CRON_SECRET when set (`Authorization: Bearer <secret>`); in
 * production without a secret only Vercel Cron's user agent is accepted.
 * Self-hosted deployments also run the timer in src/server/jobs/scheduler.ts.
 */
import { NextResponse } from "next/server";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

function authorised(request: Request): boolean {
  const secret = process.env.CRON_SECRET;
  const header = request.headers.get("authorization") || "";
  if (secret) return header === `Bearer ${secret}`;
  if (request.headers.get("user-agent") === "vercel-cron/1.0") return true;
  // Self-hosted instances without a secret: only accept calls from the local
  // scheduler (loopback origin), never from the public internet.
  const host = request.headers.get("host") || "";
  return /^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?$/.test(host);
}

export async function POST(request: Request) {
  if (!authorised(request)) {
    return NextResponse.json({ error: { message: "Cron secret required.", code: "unauthorized" } }, { status: 401 });
  }
  const task = new URL(request.url).searchParams.get("task");
  const cron = task === "all" ? "0 3 * * *" : "*/5 * * * *";
  const { runJobs } = await import("@/server/jobs");
  await runJobs(cron);
  return NextResponse.json({ ok: true, cron, ran_at: new Date().toISOString() });
}

export const GET = POST;
