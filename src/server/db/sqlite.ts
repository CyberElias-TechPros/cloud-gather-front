/**
 * Local SQLite database adapter (better-sqlite3).
 *
 * Used whenever DATABASE_URL is unset or points at a local file
 * (`file:./data/cloudgather.db`, `./data/app.db`). Synchronous under the hood,
 * wrapped in promises so the API code stays runtime-agnostic.
 *
 * better-sqlite3 is a native module and therefore marked as an external
 * package in next.config.ts — it is never bundled into the Edge/React build.
 */
import "server-only";
import fs from "node:fs";
import path from "node:path";
import BetterSqlite from "better-sqlite3";
import type { Database as SqliteHandle } from "better-sqlite3";
import type { Database, PreparedStatement, QueryResult, SqlParams } from "./types";

/** Parameters: D1 accepted booleans; normalise to what SQLite binds. */
function normalise(values: unknown[]): (string | number | bigint | null | Uint8Array | Record<string, unknown>)[] {
  return values.map((value) => {
    if (typeof value === "boolean") return value ? 1 : 0;
    if (value === undefined) return null;
    if (value && typeof value === "object" && !(value instanceof Uint8Array) && !(value instanceof ArrayBuffer)) {
      // Keyed (`{ 1: value }`) parameters for named/numbered placeholders.
      return Object.fromEntries(
        Object.entries(value as Record<string, unknown>).map(([key, entry]) => [
          key,
          typeof entry === "boolean" ? (entry ? 1 : 0) : entry === undefined ? null : entry,
        ]),
      );
    }
    return value as string | number | bigint | null | Uint8Array;
  });
}

class SqliteStatement implements PreparedStatement {
  constructor(
    private readonly db: SqliteHandle,
    readonly sql: string,
    readonly params: SqlParams[] = [],
  ) {}

  bind(...values: SqlParams[]): PreparedStatement {
    return new SqliteStatement(this.db, this.sql, values);
  }

  /** Synchronous execution — also used by `batch` inside a transaction. */
  runSync(): QueryResult {
    const info = this.db.prepare(this.sql).run(...normalise(this.params));
    return { results: [], changes: info.changes, lastRowId: info.lastInsertRowid ?? null };
  }

  async first<T = Record<string, unknown>>(): Promise<T | null> {
    const row = this.db.prepare(this.sql).get(...normalise(this.params));
    return (row as T | undefined) ?? null;
  }

  async all<T = Record<string, unknown>>(): Promise<QueryResult<T>> {
    const rows = this.db.prepare(this.sql).all(...normalise(this.params)) as T[];
    return { results: rows, changes: 0, lastRowId: null };
  }

  async run(): Promise<QueryResult> {
    return this.runSync();
  }
}

export class SqliteDatabase implements Database {
  private readonly handle: SqliteHandle;

  constructor(filename: string) {
    if (filename !== ":memory:") fs.mkdirSync(path.dirname(filename), { recursive: true });
    this.handle = new BetterSqlite(filename);
    // WAL keeps readers (page loads) from blocking uploads; D1 ran with WAL too.
    if (filename !== ":memory:") this.handle.pragma("journal_mode = WAL");
    this.handle.pragma("foreign_keys = ON");
    this.handle.pragma("busy_timeout = 5000");
  }

  prepare(sql: string): PreparedStatement {
    return new SqliteStatement(this.handle, sql);
  }

  /** D1 semantics: every statement runs atomically, results in order. */
  async batch(statements: PreparedStatement[]): Promise<QueryResult[]> {
    if (!statements.length) return [];
    // better-sqlite3 transactions must be synchronous: all statements here are
    // already fully bound, so executing them eagerly is correct and atomic.
    const transaction = this.handle.transaction((list: SqliteStatement[]) =>
      list.map((statement) => statement instanceof SqliteStatement ? statement.runSync() : null),
    );
    return transaction(statements as SqliteStatement[]).map((result) => result ?? { results: [], changes: 0, lastRowId: null });
  }

  async exec(sql: string): Promise<void> {
    this.handle.exec(sql);
  }
}

export function createSqliteDatabase(url: string): SqliteDatabase {
  // Accept file:./data/app.db, sqlite:./data/app.db and plain paths.
  const filename = url.replace(/^(file:|sqlite:)/, "") || ":memory:";
  return new SqliteDatabase(filename === "" ? ":memory:" : filename);
}
