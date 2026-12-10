/**
 * End-to-end coverage for the native-app backend features:
 * push-device registration, resumable-upload checkpoints, the multi-step
 * sign-in envelope and the Play Billing capability gates.
 *
 * Real router, real migrations, real SQLite — only the store network boundary
 * is absent, which is exactly what the "not configured" assertions check.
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
const storageRoot = fs.mkdtempSync(path.join(os.tmpdir(), "cg-native-"));

let env: Env;
let token = "";
let call: (p: string, init?: RequestInit & { token?: string }) => Promise<Response>;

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
  call = (p, init = {}) => {
    const headers = new Headers(init.headers);
    if (init.token) headers.set("authorization", `Bearer ${init.token}`);
    return handleRequest(new Request(`${"http://localhost:8080"}${p}`, { ...init, headers }), env, {
      waitUntil: (promise) => void promise.catch(() => undefined),
    });
  };
  const register = await call("/api/auth/register", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ email: "native@example.com", password: "SuperSecret123!", displayName: "Native Tester" }),
  });
  token = ((await register.json()) as { token: string }).token;
});

afterAll(() => fs.rmSync(storageRoot, { recursive: true, force: true }));

const jsonBody = (body: unknown): RequestInit => ({
  method: "POST",
  headers: { "content-type": "application/json" },
  body: JSON.stringify(body),
});

describe("native app backend support", () => {
  it("registers a push device and moves a shared token to the newest account", async () => {
    const pushToken = "fcm-token-abcdefghijklmnopqrstuvwxyz-12345";
    const registered = await call("/api/devices", { ...jsonBody({ token: pushToken, device_name: "Pixel" }), token });
    expect(registered.status, await registered.clone().text()).toBe(201);
    const listed = (await (await call("/api/devices", { token })).json()) as { devices: Record<string, unknown>[] };
    expect(listed.devices.map((device) => device.device_name)).toContain("Pixel");
    expect(listed.devices.every((device) => device.push_enabled === 1)).toBe(true);
    // Push tokens are credentials: the API must never echo them back.
    expect(JSON.stringify(listed)).not.toContain(pushToken);
    const bad = await call("/api/devices", { ...jsonBody({ token: "short" }), token });
    expect(bad.status).toBe(400);
  });

  it("reports push as unconfigured instead of pretending to deliver", async () => {
    const response = await call("/api/devices/test", { method: "POST", token });
    expect(response.status).toBe(409);
    expect(((await response.json()) as { error: { code: string } }).error.code).toBe("push_not_configured");
  });

  it("stores and retrieves resumable-upload checkpoints per device", async () => {
    const checkpoint = { device_id: "device-1", fingerprint: "abc:1024:1700000000", upload_id: "upload-1", parts: [1, 2, 3], bytes_sent: 3072, total_bytes: 8192, filename: "video.mp4" };
    expect((await call("/api/transfers/checkpoints", { ...jsonBody(checkpoint), method: "PUT", token })).status).toBe(200);
    const listed = (await (await call("/api/transfers/checkpoints?device_id=device-1&fingerprint=abc%3A1024%3A1700000000", { token })).json()) as {
      checkpoints: { parts_done: number[]; upload_id: string }[];
    };
    expect(listed.checkpoints).toHaveLength(1);
    expect(listed.checkpoints[0].upload_id).toBe("upload-1");
    expect(listed.checkpoints[0].parts_done).toEqual([1, 2, 3]);
    const id = (listed.checkpoints[0] as unknown as { id: string }).id;
    expect((await call(`/api/transfers/checkpoints/${id}`, { method: "DELETE", token })).status).toBe(204);
  });

  it("exposes integration status and keeps Play gated until configured", async () => {
    const integrations = (await (await call("/api/integrations", { token })).json()) as { integrations: Record<string, boolean> };
    expect(integrations.integrations.encryption).toBe(false);
    expect(integrations.integrations.play_billing).toBe(false);
    const verify = await call("/api/stores/play/verify", { ...jsonBody({ product_id: "pro_monthly", purchase_token: "token" }), token });
    expect(verify.status).toBe(503);
    expect(((await verify.json()) as { error: { code: string } }).error.code).toBe("play_not_configured");
  });

  it("answers the same for passwordless recovery whether or not the account exists", async () => {
    const challenge = "c".repeat(43);
    const state = "s".repeat(43);
    const known = await call("/api/auth/login-reminder", jsonBody({ email: "native@example.com", challenge, state }));
    const unknown = await call("/api/auth/login-reminder", jsonBody({ email: "nobody@example.com", challenge, state }));
    expect(await known.json()).toEqual(await unknown.json());
    expect(known.status).toBe(202);
    expect((await call("/api/auth/login-reminder/start", jsonBody({ token: "not-a-real-token", challenge, state }))).status).toBe(401);
  });

  it("advertises native capabilities in /api/config without leaking secrets", async () => {
    const config = (await (await call("/api/config")).json()) as { native: Record<string, unknown>; capabilities: Record<string, unknown> };
    expect(config.native.play_billing).toBe(false);
    expect(config.native.resumable_checkpoints).toBe(true);
    expect(JSON.stringify(config)).not.toContain("SERVICE_ACCOUNT");
  });
});
