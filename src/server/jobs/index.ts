/**
 * Server-side job runner used by the cron endpoint and admin tools.
 * Lives beside (but separate from) the scheduler so the instrumentation bundle
 * never imports the database layer directly.
 */
import "server-only";
import { runScheduledTask } from "../api";
import { getEnv, runtimeReady } from "../runtime";

/** Runs one cron schedule now: queue drain (every 5 minutes) or full pass (daily). */
export async function runJobs(cron: string): Promise<void> {
  await runtimeReady();
  await runScheduledTask(cron, getEnv());
}
