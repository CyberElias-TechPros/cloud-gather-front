/**
 * In-process scheduler for the maintenance jobs that used to be Cloudflare
 * Cron Triggers. Started once from `instrumentation.ts` (Node.js runtime).
 *
 *   every 5 minutes → drain the email outbox and webhook retries
 *   03:00 UTC daily  → full maintenance pass (trash, accounts, ephemera, quotas)
 *   Monday 08:00 UTC → weekly digest
 *
 * The timer calls the app's own cron endpoint over HTTP, which keeps this module
 * free of database imports — instrumentation is compiled for every runtime and
 * must not pull native modules into the webpack graph.
 *
 * The same endpoint is what hosts that sleep between requests (Vercel) call from
 * `vercel.json` crons.
 */
import "server-only";

const MINUTE = 60_000;

const globalForCron = globalThis as unknown as {
  __cloudgatherScheduler?: NodeJS.Timeout;
  __cloudgatherLastRun?: Record<string, number>;
};

function shouldRun(slot: string, minIntervalMs: number): boolean {
  const last = globalForCron.__cloudgatherLastRun?.[slot] ?? 0;
  if (Date.now() - last < minIntervalMs) return false;
  globalForCron.__cloudgatherLastRun = { ...(globalForCron.__cloudgatherLastRun || {}), [slot]: Date.now() };
  return true;
}

function cronUrl(task?: "all"): string {
  const base = process.env.APP_URL?.replace(/\/$/, "") || `http://127.0.0.1:${process.env.PORT || 8080}`;
  return `${base}/api/internal/cron${task ? `?task=${task}` : ""}`;
}

async function invoke(task?: "all"): Promise<void> {
  const headers: Record<string, string> = { "content-type": "application/json" };
  if (process.env.CRON_SECRET) headers.authorization = `Bearer ${process.env.CRON_SECRET}`;
  const response = await fetch(cronUrl(task), { method: "POST", headers });
  if (!response.ok) throw new Error(`cron endpoint responded ${response.status}`);
}

async function tick(): Promise<void> {
  const now = new Date();
  try {
    if (shouldRun("frequent", 5 * MINUTE)) await invoke();
    if (now.getUTCHours() === 3 && now.getUTCMinutes() < 5 && shouldRun("daily", 23 * 60 * MINUTE)) await invoke("all");
    if (now.getUTCDay() === 1 && now.getUTCHours() === 8 && now.getUTCMinutes() < 5 && shouldRun("weekly", 6 * 24 * 60 * MINUTE)) await invoke("all");
  } catch (error) {
    console.error(JSON.stringify({ level: "error", message: "cron_tick_failed", error: String(error) }));
  }
}

/** Idempotent: multiple calls (dev HMR, several route workers) keep one timer. */
export function startScheduler(): void {
  if (globalForCron.__cloudgatherScheduler) return;
  if ((process.env.CRON_ENABLED || "1").toLowerCase() === "false") return;
  // Vercel functions are short-lived request scopes; vercel.json crons cover them.
  if (process.env.VERCEL) return;

  const timer = setInterval(() => void tick(), MINUTE);
  timer.unref?.();
  globalForCron.__cloudgatherScheduler = timer;
  console.log(JSON.stringify({ level: "info", message: "scheduler_started" }));
}
