/**
 * Hosted libSQL / Turso database adapter.
 *
 * Used when DATABASE_URL starts with `libsql://`, `https://`, `http://`, `ws://`
 * or `wss://` (e.g. Turso, sqld, a Dockerised libSQL server). Same API contract
 * as the local SQLite adapter, so routes are identical either way.
 */
import "server-only";
import { createClient, type Client, type InStatement, type ResultSet } from "@libsql/client";
import type { Database, PreparedStatement, QueryResult, SqlParams } from "./types";

function normalise(values: SqlParams[]): unknown[] {
  return values.map((value) => {
    if (typeof value === "boolean") return value ? 1 : 0;
    if (value === undefined) return null;
    if (value && typeof value === "object" && !(value instanceof Uint8Array)) {
      return Object.fromEntries(
        Object.entries(value as Record<string, unknown>).map(([key, entry]) => [
          key,
          typeof entry === "boolean" ? (entry ? 1 : 0) : entry === undefined ? null : entry,
        ]),
      );
    }
    return value;
  });
}

function toRows<T>(set: ResultSet): T[] {
  return set.rows.map((row) => {
    const output: Record<string, unknown> = {};
    set.columns.forEach((column, index) => {
      const value = row[index];
      // libSQL returns BigInt for INTEGER columns in some configs; JSON can't encode it.
      output[column] = typeof value === "bigint" ? Number(value) : value;
    });
    return output as T;
  });
}

function toResult(set: ResultSet): QueryResult {
  return {
    results: toRows(set),
    changes: set.rowsAffected,
    lastRowId: typeof set.lastInsertRowid === "bigint" ? Number(set.lastInsertRowid) : (set.lastInsertRowid ?? null),
  };
}

class LibsqlStatement implements PreparedStatement {
  constructor(
    private readonly db: LibsqlDatabase,
    private readonly sql: string,
    private readonly params: SqlParams[] = [],
  ) {}

  bind(...values: SqlParams[]): PreparedStatement {
    return new LibsqlStatement(this.db, this.sql, values);
  }

  statement(): InStatement {
    return { sql: this.sql, args: normalise(this.params) as string[] };
  }

  async first<T = Record<string, unknown>>(): Promise<T | null> {
    const set = await this.db.client.execute(this.statement());
    return (toRows<T>(set)[0] as T | undefined) ?? null;
  }

  async all<T = Record<string, unknown>>(): Promise<QueryResult<T>> {
    const set = await this.db.client.execute(this.statement());
    return { results: toRows<T>(set), changes: set.rowsAffected, lastRowId: null };
  }

  async run(): Promise<QueryResult> {
    return toResult(await this.db.client.execute(this.statement()));
  }
}

export class LibsqlDatabase implements Database {
  readonly client: Client;

  constructor(url: string, authToken?: string) {
    this.client = createClient({ url, authToken });
  }

  prepare(sql: string): PreparedStatement {
    return new LibsqlStatement(this, sql);
  }

  async batch(statements: PreparedStatement[]): Promise<QueryResult[]> {
    const compiled = statements
      .filter((statement): statement is LibsqlStatement => statement instanceof LibsqlStatement)
      .map((statement) => statement.statement());
    if (!compiled.length) return [];
    const sets = await this.client.batch(compiled, "write");
    return sets.map(toResult);
  }

  async exec(sql: string): Promise<void> {
    await this.client.executeMultiple(sql);
  }
}

export function createLibsqlDatabase(url: string, authToken?: string): LibsqlDatabase {
  return new LibsqlDatabase(url, authToken);
}
