/** Native-only OAuth handoff, bound to an app-held S256 verifier and single use. */
import { Router } from "../core/router";
import { all, first, run } from "../core/db";
import { badRequest, conflict, json, noContent, notFound, readJson, unauthorized } from "../core/http";
import { randomToken, sha256Base64Url, sha256Hex } from "../core/crypto";
import { id, inMinutes } from "../core/util";
import { apiUrl, capabilities } from "../env";
import type { Ctx } from "../core/context";
import { loadUserById } from "../core/context";
import { MOBILE_TOKEN } from "../core/mobileOAuth";
import { createSession } from "./auth";
import { sendEmail, templates } from "../core/email";
import { audit } from "../core/audit";
import { playConfigured, playProductMap } from "../core/stores";
import { API_VERSION } from "./system";

export const mobileRoutes = new Router();

mobileRoutes.post("/api/mobile/oauth/start", async (ctx) => {
  const body = await readJson<{ challenge?: string; state?: string }>(ctx.request);
  if (!MOBILE_TOKEN.test(body.challenge || "") || !MOBILE_TOKEN.test(body.state || "")) {
    throw badRequest("An S256 challenge and a random client state are required.");
  }
  const flow = randomToken();
  await run(ctx.env, "DELETE FROM mobile_oauth_flows WHERE datetime(expires_at) <= datetime('now')");
  await run(ctx.env,
    "INSERT INTO mobile_oauth_flows(id_hash, challenge, client_state, expires_at) VALUES(?, ?, ?, ?)",
    await sha256Hex(flow), body.challenge, body.state, inMinutes(10));
  return json({ redirect: `${apiUrl(ctx.env)}/mobile/oauth/return?flow=${flow}` });
}, { rateLimit: { limit: 20, windowSeconds: 900 }, summary: "Start a verifier-bound Android sign-in" });

/** Called inside the validated social callback, before any session is minted. */
export async function finishMobileOAuth(ctx: Ctx, flow: string, userId: string): Promise<Response> {
  const code = randomToken();
  const row = await first<{ client_state: string }>(ctx.env,
    `UPDATE mobile_oauth_flows SET user_id = ?, code_hash = ?, expires_at = ?
     WHERE id_hash = ? AND user_id IS NULL AND datetime(expires_at) > datetime('now') RETURNING client_state`,
    userId, await sha256Hex(code), inMinutes(2), await sha256Hex(flow));
  if (!row) throw badRequest("This Android sign-in expired. Start again.", "mobile_flow_expired");
  return Response.redirect(`cloudgather://oauth?code=${code}&state=${encodeURIComponent(row.client_state)}`, 302);
}

mobileRoutes.post("/api/mobile/oauth/exchange", async (ctx) => {
  const body = await readJson<{ code?: string; verifier?: string }>(ctx.request);
  if (!MOBILE_TOKEN.test(body.code || "") || !MOBILE_TOKEN.test(body.verifier || "")) throw badRequest("Invalid authorization code or verifier.");
  // DELETE RETURNING is atomic: concurrent exchanges cannot both redeem a code.
  // A wrong verifier does not consume someone else's pending authorization.
  const row = await first<{ user_id: string }>(ctx.env,
    `DELETE FROM mobile_oauth_flows WHERE code_hash = ? AND challenge = ?
     AND user_id IS NOT NULL AND datetime(expires_at) > datetime('now') RETURNING user_id`,
    await sha256Hex(body.code!), await sha256Base64Url(body.verifier!));
  if (!row) throw unauthorized("This Android sign-in expired or was already used.", "mobile_code_invalid");
  const user = await loadUserById(ctx.env, row.user_id);
  if (!user || user.status === "suspended") throw unauthorized("This account is not available.");
  ctx.user = user;
  if (user.totp_enabled) {
    const challenge = randomToken();
    await run(ctx.env, "INSERT INTO mfa_challenges(id, user_id, token_hash, expires_at) VALUES(?, ?, ?, ?)",
      id(), user.id, await sha256Hex(challenge), inMinutes(10));
    return json({ mfa_required: true, challenge, methods: ["totp", "recovery_code"] });
  }
  await audit(ctx, { action: "user.login", resourceType: "user", resourceId: user.id, details: { client: "android" } });
  return json(await createSession(ctx, user, "android"));
}, { rateLimit: { limit: 20, windowSeconds: 900 }, summary: "Redeem a single-use Android authorization code" });

/* ---------------------------------------------------------------- devices */

/**
 * Push registration for native builds. A token belongs to exactly one account:
 * registering it elsewhere moves it, so a shared device never leaks alerts.
 */
mobileRoutes.post("/api/devices", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const body = await readJson<{ token?: string; platform?: string; device_name?: string; app_version?: string }>(ctx.request);
  const token = String(body.token || "").trim();
  if (token.length < 20 || token.length > 4096) throw badRequest("A valid push token is required.", "invalid_token");
  const platform = body.platform === "android" ? "android" : "android";
  await run(ctx.env, "DELETE FROM device_tokens WHERE token = ? AND user_id != ?", token, user.id);
  await run(
    ctx.env,
    `INSERT INTO device_tokens(id, user_id, platform, token, device_name, app_version, push_enabled, last_seen_at)
     VALUES(?, ?, ?, ?, ?, ?, 1, ?)
     ON CONFLICT(user_id, token) DO UPDATE SET
       device_name = excluded.device_name, app_version = excluded.app_version,
       push_enabled = 1, last_seen_at = excluded.last_seen_at`,
    id(),
    user.id,
    platform,
    token,
    (body.device_name || "").slice(0, 80) || null,
    (body.app_version || "").slice(0, 40) || null,
    new Date().toISOString(),
  );
  return json({ ok: true }, 201);
}, { auth: true, scope: "write", summary: "Register a device for push notifications" });

/** Accepts the device row id or the push token; the id is what the list shows. */
mobileRoutes.delete("/api/devices/:id", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const result = await run(
    ctx.env,
    "DELETE FROM device_tokens WHERE user_id = ? AND (id = ? OR token = ?)",
    user.id,
    ctx.params.id,
    ctx.params.id,
  );
  if (!result.changes) throw notFound("Device not found.", "device_not_found");
  return noContent();
}, { auth: true, scope: "write", summary: "Remove a registered device" });

mobileRoutes.get("/api/devices", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const rows = await all(
    ctx.env,
    "SELECT id, platform, device_name, app_version, push_enabled, last_seen_at, created_at FROM device_tokens WHERE user_id = ? ORDER BY last_seen_at DESC",
    user.id,
  );
  return json({ devices: rows });
}, { auth: true, scope: "read" });

/* ------------------------------------------------------- upload checkpoint */

/**
 * Durable resume points for resumable uploads.
 *
 * A checkpoint records which parts the server has already stored, so a native
 * transfer interrupted by process death, airplane mode or a lost response can
 * continue from the last confirmed part instead of restarting the file.
 * Checkpoints are keyed by the client's fingerprint of the source document,
 * so choosing the same file again finds its own checkpoint.
 */
mobileRoutes.put("/api/transfers/checkpoints", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const body = await readJson<{
    device_id?: string; fingerprint?: string; upload_id?: string; parts?: number[];
    bytes_sent?: number; total_bytes?: number; filename?: string;
  }>(ctx.request);
  const fingerprint = String(body.fingerprint || "").slice(0, 200);
  const deviceId = String(body.device_id || "").slice(0, 100);
  const uploadId = String(body.upload_id || "");
  if (!fingerprint || !deviceId || !uploadId) throw badRequest("device_id, fingerprint and upload_id are required.", "invalid_checkpoint");
  const parts = Array.isArray(body.parts) ? body.parts.filter((p) => Number.isInteger(p) && p > 0).slice(0, 10_000) : [];
  await run(
    ctx.env,
    `INSERT INTO upload_checkpoints(id, user_id, device_id, fingerprint, upload_id, parts_done, bytes_sent, total_bytes, filename, updated_at)
     VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(user_id, device_id, fingerprint) DO UPDATE SET
       upload_id = excluded.upload_id, parts_done = excluded.parts_done,
       bytes_sent = excluded.bytes_sent, total_bytes = excluded.total_bytes,
       filename = excluded.filename, updated_at = excluded.updated_at`,
    id(),
    user.id,
    deviceId,
    fingerprint,
    uploadId,
    JSON.stringify(parts),
    Math.max(0, Number(body.bytes_sent) || 0),
    Math.max(0, Number(body.total_bytes) || 0),
    (body.filename || "").slice(0, 255) || null,
    new Date().toISOString(),
  );
  return json({ ok: true });
}, { auth: true, scope: "write", summary: "Save a resumable-upload checkpoint" });

mobileRoutes.get("/api/transfers/checkpoints", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const fingerprint = ctx.url.searchParams.get("fingerprint");
  const deviceId = ctx.url.searchParams.get("device_id");
  const rows = fingerprint && deviceId
    ? await all(ctx.env, "SELECT * FROM upload_checkpoints WHERE user_id = ? AND device_id = ? AND fingerprint = ?", user.id, deviceId, fingerprint)
    : await all(ctx.env, "SELECT * FROM upload_checkpoints WHERE user_id = ? ORDER BY updated_at DESC LIMIT 100", user.id);
  return json({
    checkpoints: rows.map((row) => ({
      ...(row as Record<string, unknown>),
      parts_done: JSON.parse(String((row as { parts_done: string }).parts_done || "[]")),
    })),
  });
}, { auth: true, scope: "read" });

mobileRoutes.delete("/api/transfers/checkpoints/:id", async (ctx) => {
  const user = (ctx as Ctx).user!;
  await run(ctx.env, "DELETE FROM upload_checkpoints WHERE id = ? AND user_id = ?", ctx.params.id, user.id);
  return noContent();
}, { auth: true, scope: "write" });

/* ------------------------------------------------------- account recovery */

/**
 * Passwordless sign-in link for accounts created through a social provider,
 * which have no password to reset. The account holder proves mailbox control
 * through a single-use, one-hour token — identical in strength to a password
 * reset — and then completes a native OAuth exchange.
 */
mobileRoutes.post("/api/auth/login-reminder", async (ctx) => {
  const body = await readJson<{ email?: string; challenge?: string; state?: string }>(ctx.request);
  const email = String(body.email || "").trim().toLowerCase();
  if (!email || !MOBILE_TOKEN.test(body.challenge || "") || !MOBILE_TOKEN.test(body.state || "")) {
    throw badRequest("An email address, S256 challenge and client state are required.", "invalid_request");
  }
  // Always the same response: never reveal whether an account exists.
  const user = await first<{ id: string }>(ctx.env, "SELECT id FROM users WHERE email = ? COLLATE NOCASE", email);
  if (user) {
    const token = randomToken();
    await run(
      ctx.env,
      "INSERT INTO login_reminders(id, user_id, token_hash, expires_at) VALUES(?, ?, ?, ?)",
      id(),
      user.id,
      await sha256Hex(token),
      inMinutes(60),
    );
    const template = templates.passwordReset(ctx.env, `${apiUrl(ctx.env)}/mobile/login-reminder?token=${encodeURIComponent(token)}`);
    ctx.waitUntil(sendEmail(ctx.env, { to: email, subject: "Your CloudGather sign-in link", html: template.html, tag: "login-reminder" }).then(() => undefined, () => undefined));
  }
  return json({ ok: true, message: "If an account exists for that address, a sign-in link is on its way." }, 202);
}, { rateLimit: { limit: 10, windowSeconds: 3600 }, summary: "Email a single-use sign-in link" });

/** Redeems a reminder token for a mobile OAuth flow and returns its redirect URL. */
mobileRoutes.post("/api/auth/login-reminder/start", async (ctx) => {
  const body = await readJson<{ token?: string; challenge?: string; state?: string }>(ctx.request);
  const token = String(body.token || "");
  if (!token || !MOBILE_TOKEN.test(body.challenge || "") || !MOBILE_TOKEN.test(body.state || "")) {
    throw badRequest("A token, S256 challenge and client state are required.", "invalid_request");
  }
  const row = await first<{ id: string; user_id: string }>(
    ctx.env,
    "SELECT id, user_id FROM login_reminders WHERE token_hash = ? AND consumed_at IS NULL AND datetime(expires_at) > datetime('now')",
    await sha256Hex(token),
  );
  if (!row) throw unauthorized("This sign-in link has expired or was already used. Request a new one.", "reminder_invalid");
  await run(ctx.env, "UPDATE login_reminders SET consumed_at = ? WHERE id = ?", new Date().toISOString(), row.id);
  const user = await loadUserById(ctx.env, row.user_id);
  if (!user || user.status === "suspended") throw unauthorized("This account is not available.", "account_unavailable");

  // Reuse the same bound flow the provider callback writes into.
  const flow = randomToken();
  await run(
    ctx.env,
    "INSERT INTO mobile_oauth_flows(id_hash, challenge, client_state, user_id, expires_at) VALUES(?, ?, ?, ?, ?)",
    await sha256Hex(flow),
    body.challenge,
    body.state,
    user.id,
    inMinutes(2),
  );
  const result = await finishMobileOAuth(ctx, flow, user.id);
  const location = result.headers.get("location") || "";
  return json({ redirect: location, user: { id: user.id, email: user.email } });
}, { rateLimit: { limit: 20, windowSeconds: 900 }, summary: "Redeem a sign-in link for a native flow" });

/* ---------------------------------------------------------------- transfers */

/** Lists this account's open resumable upload sessions, newest first. */
mobileRoutes.get("/api/transfers/open", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const rows = await all(
    ctx.env,
    `SELECT id, filename, size, bytes_received, status, created_at, expires_at
       FROM upload_sessions WHERE user_id = ? AND status = 'open' AND datetime(expires_at) > datetime('now')
      ORDER BY created_at DESC LIMIT 50`,
    user.id,
  );
  return json({ uploads: rows });
}, { auth: true, scope: "read" });

/* ------------------------------------------------------------- integrations */

/** Which optional integrations this deployment actually has configured. */
mobileRoutes.get("/api/integrations", async (ctx) => {
  const caps = capabilities(ctx.env);
  return json({
    integrations: {
      email: caps.email,
      encryption: caps.encryption,
      billing: caps.billing,
      turnstile: caps.turnstile,
      push: Boolean(ctx.env.FCM_SERVER_KEY),
      play_billing: playConfigured(ctx.env),
      social: caps.social,
      providers: caps.providers,
    },
    play_products: Object.keys(playProductMap(ctx.env)),
    api_version: API_VERSION,
  });
}, { auth: true, summary: "Integration and native capability status" });

/* ------------------------------------------------------------------- push */

/**
 * Sends an FCM legacy-protocol message to every registered device of a user.
 * FCM is optional: without FCM_SERVER_KEY this reports `configured: false`
 * and never pretends delivery happened.
 */
mobileRoutes.post("/api/devices/test", async (ctx) => {
  const user = (ctx as Ctx).user!;
  const devices = await all<{ token: string; device_name: string | null }>(
    ctx.env,
    "SELECT token, device_name FROM device_tokens WHERE user_id = ? AND push_enabled = 1 LIMIT 20",
    user.id,
  );
  const key = ctx.env.FCM_SERVER_KEY;
  if (!key) throw conflict("Push delivery is not configured on this server (FCM_SERVER_KEY is missing).", "push_not_configured");
  if (!devices.length) throw conflict("This account has no registered devices yet.", "no_devices");
  let delivered = 0;
  const failures: string[] = [];
  for (const device of devices) {
    try {
      const response = await fetch("https://fcm.googleapis.com/fcm/send", {
        method: "POST",
        headers: { authorization: `key=${key}`, "content-type": "application/json" },
        body: JSON.stringify({ to: device.token, notification: { title: "CloudGather", body: "Push notifications are working." }, data: { link: "/notifications" } }),
      });
      if (response.ok) delivered += 1; else failures.push(`${device.device_name || "device"}: HTTP ${response.status}`);
    } catch (error) {
      failures.push(`${device.device_name || "device"}: ${error instanceof Error ? error.message : "failed"}`);
    }
  }
  return json({ ok: failures.length === 0, delivered, total: devices.length, failures });
}, { auth: true, scope: "write", rateLimit: { limit: 10, windowSeconds: 3600, by: "user" }, summary: "Send a test push notification" });
