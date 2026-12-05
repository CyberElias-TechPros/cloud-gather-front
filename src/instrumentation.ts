/**
 * Next.js instrumentation hook — runs once when the server boots (Node runtime).
 * Starts the background job scheduler.
 *
 * Database drivers are imported lazily by request handlers and pages
 * (`src/server/runtime.ts` → `databaseReady()`), never from here: the
 * instrumentation entry is compiled for every runtime, and native modules like
 * better-sqlite3 cannot be bundled by webpack.
 */
export async function register() {
  if (process.env.NEXT_RUNTIME !== "nodejs") return;
  const { startScheduler } = await import("./server/jobs/scheduler");
  startScheduler();
}
