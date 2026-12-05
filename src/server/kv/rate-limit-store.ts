import "server-only";

/**
 * Optional KV-style counter store used by the rate limiter.
 *
 * The limiter always has a SQL fallback (the `rate_limits` table), so no KV is
 * required. When one is provided — an in-process map by default, or a custom
 * Redis-backed adapter through KV_DRIVER — hot paths avoid a write per request.
 */
export interface RateLimitStore {
  get(key: string): Promise<string | null>;
  put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void>;
  delete(key: string): Promise<void>;
}

/** Simple TTL map — one process, resets on deploy. Good enough for single-node. */
export class MemoryRateLimitStore implements RateLimitStore {
  private readonly entries = new Map<string, { value: string; expiresAt: number }>();

  async get(key: string): Promise<string | null> {
    const entry = this.entries.get(key);
    if (!entry) return null;
    if (entry.expiresAt <= Date.now()) {
      this.entries.delete(key);
      return null;
    }
    return entry.value;
  }

  async put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void> {
    const ttl = (options?.expirationTtl ?? 60) * 1000;
    this.entries.set(key, { value, expiresAt: Date.now() + ttl });
    if (this.entries.size > 10_000) {
      const now = Date.now();
      for (const [entryKey, entry] of this.entries) if (entry.expiresAt <= now) this.entries.delete(entryKey);
    }
  }

  async delete(key: string): Promise<void> {
    this.entries.delete(key);
  }
}
