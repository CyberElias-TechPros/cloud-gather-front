/**
 * End-to-end API tests: the real router, the real migrations, a real SQLite
 * database and real object storage (temp dir). Only the network boundary is
 * simulated by handing Requests to `handleRequest` — exactly what the Next.js
 * route handler does for every `/api/*` call.
 */
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { handleRequest } from "../index";
import type { Env } from "../env";
import { SqliteDatabase } from "../../db/sqlite";
import { LocalDiskStorage } from "../../storage/local";

const MIGRATIONS = path.join(__dirname, "..", "..", "db", "migrations");
const storageRoot = fs.mkdtempSync(path.join(os.tmpdir(), "cg-api-"));

let env: Env;

beforeAll(async () => {
  const db = new SqliteDatabase(":memory:");
  for (const file of fs.readdirSync(MIGRATIONS).filter((f) => f.endsWith(".sql")).sort()) {
    await db.exec(fs.readFileSync(path.join(MIGRATIONS, file), "utf8"));
  }
  env = {
    DB: db,
    FILES: new LocalDiskStorage(storageRoot),
    ALLOWED_ORIGINS: "http://localhost:8080",
    APP_URL: "http://localhost:8080",
    ENVIRONMENT: "test",
    ADMIN_EMAIL: "admin@example.com",
  };
});

afterAll(() => fs.rmSync(storageRoot, { recursive: true, force: true }));

const BASE = "http://localhost:8080";

function call(path: string, init: RequestInit & { token?: string; cookie?: string } = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  if (init.token) headers.set("authorization", `Bearer ${init.token}`);
  if (init.cookie) headers.set("cookie", init.cookie);
  return handleRequest(
    new Request(`${BASE}${path}`, { ...init, headers }),
    env,
    { waitUntil: (promise) => void promise.catch(() => undefined) },
  );
}

async function json<T>(response: Response): Promise<T> {
  return (await response.json()) as T;
}

describe("API surface", () => {
  let token = "";
  let fileId = "";

  it("reports capabilities without leaking secrets", async () => {
    const response = await call("/api/config");
    expect(response.status).toBe(200);
    const body = await json<{ capabilities: Record<string, unknown>; policy: { registration_enabled: boolean } }>(response);
    expect(body.policy.registration_enabled).toBe(true);
    // Only booleans/URLs are published — never key names or values.
    expect(JSON.stringify(body)).not.toMatch(/API_KEY|SECRET_KEY|access_token/);
  });

  it("serves the OpenAPI document", async () => {
    const response = await call("/api/openapi.json");
    const document = await json<{ openapi: string; paths: Record<string, unknown> }>(response);
    expect(document.openapi).toBe("3.0.3");
    expect(document.paths["/api/auth/login"]).toBeTruthy();
    expect(document.paths["/api/files"]).toBeTruthy();
  });

  it("registers the first ADMIN_EMAIL as an administrator and sets a session cookie", async () => {
    const response = await call("/api/auth/register", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ email: "admin@example.com", password: "SuperSecret123!", displayName: "Owner" }),
    });
    expect(response.status).toBe(201);
    const body = await json<{ token: string; user: { role: string; email: string } }>(response);
    expect(body.user.role).toBe("admin");
    token = body.token;

    const cookie = response.headers.get("set-cookie") || "";
    expect(cookie).toContain("cloudgather_session=");
    expect(cookie).toContain("HttpOnly");
  });

  it("authenticates with the session cookie as well as the bearer token", async () => {
    const response = await call("/api/auth/me", { cookie: `cloudgather_session=${token}` });
    expect(response.status).toBe(200);
    const body = await json<{ user: { email: string } }>(response);
    expect(body.user.email).toBe("admin@example.com");
  });

  it("uploads a file to managed storage, lists it and streams it back", async () => {
    // Assemble the multipart body explicitly so the request always carries a
    // Content-Length (browser uploads do) — this is byte-identical to what the
    // Files page sends for a small file.
    const boundary = "----cloudgathertest";
    const bytes = Buffer.concat([
      Buffer.from(`--${boundary}\r\n`),
      Buffer.from('Content-Disposition: form-data; name="file"; filename="notes.txt"\r\n'),
      Buffer.from("Content-Type: text/plain\r\n\r\n"),
      Buffer.from("cloudgather test file\n"),
      Buffer.from(`\r\n--${boundary}--\r\n`),
    ]);

    const upload = await call("/api/files/upload", {
      method: "POST",
      token,
      headers: { "content-type": `multipart/form-data; boundary=${boundary}`, "content-length": String(bytes.length) },
      body: new Uint8Array(bytes),
    });
    expect(upload.status).toBe(201);
    const created = await json<{ file: { id: string; filename: string; size: number; storage_kind: string } }>(upload);
    expect(created.file.filename).toBe("notes.txt");
    expect(created.file.storage_kind).toBe("managed");
    expect(created.file.size).toBe(22);
    fileId = created.file.id;

    const listing = await call("/api/files", { token });
    const { files } = await json<{ files: { id: string }[] }>(listing);
    expect(files.map((file) => file.id)).toContain(fileId);

    const download = await call(`/api/files/${fileId}/download`, { token });
    expect(download.status).toBe(200);
    expect(download.headers.get("content-disposition")).toContain("notes.txt");
    expect(await download.text()).toBe("cloudgather test file\n");
  });

  it("creates, renames and trashes folders through the same API", async () => {
    const folder = await call("/api/folders", {
      method: "POST",
      token,
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ name: "Invoices" }),
    });
    expect(folder.status).toBe(201);
    const { file } = await json<{ file: { id: string; path: string } }>(folder);
    expect(file.path).toBe("/Invoices");

    const renamed = await call(`/api/files/${file.id}`, {
      method: "PATCH",
      token,
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ filename: "Receipts" }),
    });
    expect((await json<{ file: { filename: string } }>(renamed)).file.filename).toBe("Receipts");

    const removed = await call(`/api/files/${file.id}`, { method: "DELETE", token });
    expect(removed.status).toBe(204);
    const trash = await json<{ files: { id: string }[] }>(await call("/api/trash", { token }));
    expect(trash.files.map((item) => item.id)).toContain(file.id);
  });

  it("rejects anonymous access to private data", async () => {
    const response = await call("/api/files");
    expect(response.status).toBe(401);
    const body = await json<{ error: { code: string } }>(response);
    expect(body.error.code).toBeTruthy();
  });

  it("enforces administrator-only routes", async () => {
    const register = await call("/api/auth/register", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ email: "member@example.com", password: "SuperSecret123!", displayName: "Member" }),
    });
    const { token: memberToken } = await json<{ token: string }>(register);
    expect((await call("/api/admin/stats", { token: memberToken })).status).toBe(403);
    expect((await call("/api/admin/stats", { token })).status).toBe(200);
  });

  it("invalidates the session on logout", async () => {
    const logout = await call("/api/auth/logout", { method: "POST", token });
    expect(logout.status).toBe(204);
    expect((logout.headers.get("set-cookie") || "")).toContain("Max-Age=0");
    expect((await call("/api/auth/me", { token })).status).toBe(401);
  });
});
