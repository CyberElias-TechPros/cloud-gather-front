import "server-only";

/**
 * Portable SQL database contract.
 *
 * The API was originally written against Cloudflare D1; this module keeps the
 * same small surface (prepare/bind/first/all/run/batch) so every route module
 * stays untouched while the implementation moves to SQLite / libSQL, which run
 * anywhere Node.js runs (local disk, Turso, libSQL server, Docker volume…).
 *
 * Implementations live next to this file:
 *   • sqlite.ts        — local SQLite via better-sqlite3 (`file:./data/cloudgather.db`)
 *   • libsql.ts        — hosted libSQL / Turso (`libsql://…` URLs)
 */

/** Parameter values accepted by every statement. */
export type SqlValue = string | number | bigint | boolean | null | Uint8Array;

/**
 * Bind values: positional (`?`) or keyed (`?1`, `:name`) parameters. D1 allowed
 * binding a single value to a repeated numbered parameter; SQLite requires the
 * keyed form, so those call sites pass `{ 1: value }`.
 */
export type SqlParams = SqlValue | Readonly<Record<string, SqlValue>>;

export interface QueryResult<T = Record<string, unknown>> {
  results: T[];
  /** Number of rows changed by INSERT/UPDATE/DELETE (D1's `meta.changes`). */
  changes: number;
  lastRowId: number | bigint | null;
}

/** A prepared, immutable statement ready to execute. */
export interface PreparedStatement {
  bind(...values: SqlParams[]): PreparedStatement;
  /** First row or null — matches D1's `.first()`. */
  first<T = Record<string, unknown>>(): Promise<T | null>;
  all<T = Record<string, unknown>>(): Promise<QueryResult<T>>;
  run(): Promise<QueryResult>;
}

export interface Database {
  prepare(sql: string): PreparedStatement;
  /** Executes statements in a single implicit transaction. */
  batch(statements: PreparedStatement[]): Promise<QueryResult[]>;
  /** Raw multi-statement script (migrations only). */
  exec(sql: string): Promise<void>;
}
