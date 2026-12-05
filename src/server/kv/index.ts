/**
 * Optional KV bootstrap. KV_DRIVER defaults to `memory` when `KV_ENABLED=1`;
 * everything works without it because the rate limiter falls back to SQL.
 */
import "server-only";
import type { RateLimitStore } from "./rate-limit-store";
import { MemoryRateLimitStore } from "./rate-limit-store";

export type { RateLimitStore } from "./rate-limit-store";

const globalForKv = globalThis as unknown as { __cloudgatherKv?: RateLimitStore };

export function createKv(): RateLimitStore | undefined {
  if (globalForKv.__cloudgatherKv) return globalForKv.__cloudgatherKv;
  const enabled = (process.env.KV_ENABLED || "").toLowerCase();
  if (enabled !== "1" && enabled !== "true") return undefined;
  return (globalForKv.__cloudgatherKv = new MemoryRateLimitStore());
}
