/**
 * Integration tests for the portable SQL layer. These run the real migration
 * files against an in-memory SQLite database and exercise the D1-compatible
 * helpers (first / all / run / batch / numbered parameters).
 */
import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { SqliteDatabase } from "../sqlite";
import type { Database } from "../types";

const MIGRATIONS = path.join(__dirname, "..", "migrations");

function migrated(): Database {
  const db = new SqliteDatabase(":memory:");
  for (const file of fs.readdirSync(MIGRATIONS).filter((f) => f.endsWith(".sql")).sort()) {
    db["handle"].exec(fs.readFileSync(path.join(MIGRATIONS, file), "utf8"));
  }
  return db;
}

describe("SQL migrations", () => {
  it("apply cleanly in order and seed the blog + settings", async () => {
    const db = migrated();
    const posts = await db.prepare("SELECT count(*) AS value FROM blog_posts WHERE published = 1").first<{ value: number }>();
    const settings = await db.prepare("SELECT count(*) AS value FROM system_settings").first<{ value: number }>();
    expect(Number(posts?.value)).toBeGreaterThan(0);
    expect(Number(settings?.value)).toBeGreaterThan(0);
  });

  it("enforces the documented constraints", async () => {
    const db = migrated();
    await db
      .prepare("INSERT INTO users(id, email, password_hash, password_salt, display_name) VALUES(?, ?, ?, ?, ?)")
      .bind("u1", "a@example.com", "hash", "salt", "A")
      .run();
    await expect(
      db.prepare("INSERT INTO users(id, email, password_hash, password_salt, display_name) VALUES(?, ?, ?, ?, ?)").bind("u2", "A@Example.com", "hash", "salt", "B").run(),
    ).rejects.toThrow(); // email is UNIQUE COLLATE NOCASE
  });
});

describe("statement helpers", () => {
  it("binds positional and keyed parameters", async () => {
    const db = migrated();
    await db.prepare("INSERT INTO rate_limits(key, window_start, count, expires_at) VALUES(?, ?, ?, ?)").bind("k", 1, 1, 9_999_999_999).run();
    const row = await db.prepare("SELECT count FROM rate_limits WHERE key = ?").bind("k").first<{ count: number }>();
    expect(row?.count).toBe(1);

    // `?1` repeated — the D1 style used by the entitlements query.
    const keyed = await db
      .prepare("SELECT count(*) AS a FROM rate_limits WHERE key = ?1 AND window_start = ?2")
      .bind({ 1: "k", 2: 1 })
      .first<{ a: number }>();
    expect(keyed?.a).toBe(1);
  });

  it("runs batches inside a transaction and reports changed rows", async () => {
    const db = migrated();
    const [, update] = await db.batch([
      db.prepare("INSERT INTO system_settings(key, value) VALUES(?, ?)").bind("test_key", '"a"'),
      db.prepare("UPDATE system_settings SET value = ? WHERE key = ?").bind('"b"', "test_key"),
    ]);
    expect(update.changes).toBe(1);
    const row = await db.prepare("SELECT value FROM system_settings WHERE key = ?").bind("test_key").first<{ value: string }>();
    expect(row?.value).toBe('"b"');
  });

  it("returns null for a missing row instead of throwing", async () => {
    const db = migrated();
    expect(await db.prepare("SELECT * FROM users WHERE id = ?").bind("nope").first()).toBeNull();
  });
});
