/**
 * Database bootstrap: chooses the right driver for DATABASE_URL, keeps a single
 * connection per process, and applies pending SQL migrations on first use.
 *
 *   DATABASE_URL unset / file:./data/cloudgather.db / ./data/app.db
 *     → local SQLite through better-sqlite3 (zero setup, survives restarts)
 *
 *   DATABASE_URL=libsql://<db>.turso.io  (+ DATABASE_AUTH_TOKEN)
 *     → hosted libSQL / Turso for production
 */
import "server-only";
import fs from "node:fs";
import path from "node:path";
import type { Database } from "./types";
import { createSqliteDatabase } from "./sqlite";
import { createLibsqlDatabase } from "./libsql";

export type { Database, PreparedStatement, QueryResult, SqlValue } from "./types";

const MIGRATIONS_DIR = path.join(process.cwd(), "src", "server", "db", "migrations");

const isRemote = (url: string) => /^(libsql|https?|wss?):\/\//i.test(url);

interface Bootstrap {
  db: Database;
  migrated: Promise<void>;
}

const globalForDb = globalThis as unknown as { __cloudgatherDb?: Bootstrap };

function migrations(): { id: string; sql: string }[] {
  return fs
    .readdirSync(MIGRATIONS_DIR)
    .filter((file) => file.endsWith(".sql"))
    .sort()
    .map((file) => ({ id: file, sql: fs.readFileSync(path.join(MIGRATIONS_DIR, file), "utf8") }));
}

/** Applies any migration that has not been recorded in `schema_migrations`. */
async function migrate(db: Database): Promise<void> {
  await db.exec(`CREATE TABLE IF NOT EXISTS schema_migrations (
    id TEXT PRIMARY KEY,
    applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
  )`);
  const applied = new Set(
    (await db.prepare("SELECT id FROM schema_migrations").all<{ id: string }>()).results.map((row) => row.id),
  );

  for (const migration of migrations()) {
    if (applied.has(migration.id)) continue;
    // Migrations are idempotent guards + DDL/DML; wrap each in a transaction
    // where the driver allows it (SQLite DDL is transactional).
    await db.exec("BEGIN");
    try {
      await db.exec(migration.sql);
      await db.prepare("INSERT INTO schema_migrations(id) VALUES(?)").bind(migration.id).run();
      await db.exec("COMMIT");
    } catch (error) {
      await db.exec("ROLLBACK").catch(() => undefined);
      throw new Error(`Migration ${migration.id} failed: ${error instanceof Error ? error.message : String(error)}`);
    }
  }
}

function bootstrap(): Bootstrap {
  const url = process.env.DATABASE_URL?.trim() || "file:./data/cloudgather.db";
  const db = isRemote(url)
    ? createLibsqlDatabase(url, process.env.DATABASE_AUTH_TOKEN?.trim() || undefined)
    : createSqliteDatabase(url);
  return { db, migrated: migrate(db) };
}

const state = globalForDb.__cloudgatherDb ?? (globalForDb.__cloudgatherDb = bootstrap());

export const db = state.db;

/** Resolves once every SQL migration has been applied (idempotent, runs once). */
export const databaseReady = () => state.migrated;
