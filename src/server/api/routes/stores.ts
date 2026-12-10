/**
 * Store purchases from the native Android app.
 *
 * The Play Billing flow is:
 *   1. App launches Google Play Billing, receives a `purchaseToken`.
 *   2. App POSTs that token here *and nothing else that matters*.
 *   3. This server asks Google what the token really is, maps the Play
 *      product to a CloudGather plan, acknowledges the purchase and applies
 *      the entitlement. A client can never grant itself a plan.
 *   4. Google calls `/api/stores/google/notifications` for renewals, pauses,
 *      expiries and refunds; the same verification path re-syncs the plan.
 *
 * Without Play credentials every endpoint reports `play_not_configured` — it
 * never fakes a purchase.
 */
import { Router } from "../core/router";
import { loadUserById, requireAdmin, requireUser } from "../core/context";
import { all, first, run } from "../core/db";
import { badRequest, json, readJson, unavailable } from "../core/http";
import { audit, systemAudit } from "../core/audit";
import type { Env } from "../env";
import { getEntitlements } from "../core/entitlements";
import { notify } from "../core/notify";
import { templates } from "../core/email";
import { id, now } from "../core/util";
import {
  acknowledgePlaySubscription,
  getPlaySubscription,
  playConfigured,
  playProductMap,
  type PlaySubscriptionPurchase,
} from "../core/stores";

export const storeRoutes = new Router();

/** Re-reads the purchase from Google, then applies or revokes the plan. */
async function syncPurchase(
  env: Env,
  userId: string,
  productId: string,
  purchaseToken: string,
  source: "client" | "notification",
): Promise<{ purchase: PlaySubscriptionPurchase; planId: string | null }> {
  const products = playProductMap(env);
  const purchase = await getPlaySubscription(env, productId, purchaseToken);
  const mapped = products[purchase.productId] || products[productId] || null;

  await run(
    env,
    `INSERT INTO purchase_verifications(id, user_id, store, product_id, purchase_token, purchase_state, plan_id, interval, acknowledged, raw, verified_at)
     VALUES(?, ?, 'google_play', ?, ?, ?, ?, ?, 0, ?, ?)
     ON CONFLICT(store, purchase_token) DO UPDATE SET
       purchase_state = excluded.purchase_state, raw = excluded.raw, verified_at = excluded.verified_at`,
    id(),
    userId,
    purchase.productId,
    purchaseToken,
    purchase.purchaseState,
    mapped?.plan_id || null,
    mapped?.interval || null,
    JSON.stringify(purchase),
    now(),
  );

  const active = purchase.purchaseState === 1;
  const user = await loadUserById(env, userId);
  if (!user) throw badRequest("Account not found.", "user_not_found");

  if (active && mapped) {
    await run(
      env,
      `INSERT INTO subscriptions(id, user_id, provider, provider_subscription_id, provider_customer_id, plan, interval, status, amount, currency, current_period_start, current_period_end, cancel_at_period_end, created_at, updated_at)
       VALUES(?, ?, 'google_play', ?, ?, ?, ?, 'active', 0, 'usd', ?, ?, 0, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET
         provider = 'google_play', provider_subscription_id = excluded.provider_subscription_id,
         plan = excluded.plan, interval = excluded.interval, status = 'active',
         current_period_start = excluded.current_period_start, current_period_end = excluded.current_period_end,
         cancel_at_period_end = 0, updated_at = excluded.updated_at`,
      id(),
      userId,
      purchaseToken,
      purchase.orderId || null,
      mapped.plan_id,
      mapped.interval,
      now(),
      purchase.expiryTimeMillis ? new Date(Number(purchase.expiryTimeMillis)).toISOString() : now(),
      now(),
      now(),
    );
    if (user.plan !== mapped.plan_id) {
      await run(env, "UPDATE users SET plan = ?, updated_at = ? WHERE id = ?", mapped.plan_id, now(), userId);
      await systemAudit(env, "billing.store_purchase_applied", { userId, plan: mapped.plan_id, interval: mapped.interval, source, store: "google_play" });
      const template = templates.welcome(env, user.display_name || user.email.split("@")[0]);
      await notify(env, {
        userId,
        type: "billing.updated",
        title: `Your CloudGather ${mapped.plan_id} plan is active`,
        body: "Your Google Play purchase was verified and applied to this account.",
        link: "/billing",
        email: template,
      });
    }
    if (!purchase.acknowledgementState) {
      await acknowledgePlaySubscription(env, purchase.productId, purchaseToken);
      await run(env, "UPDATE purchase_verifications SET acknowledged = 1 WHERE store = 'google_play' AND purchase_token = ?", purchaseToken);
    }
  } else if (!active && mapped) {
    // Canceled/paused/expired/refunded: drop back to the free plan rather than
    // leaving a paid entitlement in place.
    await run(
      env,
      "UPDATE subscriptions SET status = ?, updated_at = ? WHERE user_id = ? AND provider = 'google_play'",
      purchase.purchaseState === 2 ? "canceled" : purchase.purchaseState === 3 ? "paused" : "expired",
      now(),
      userId,
    );
    if (user.plan !== "free") {
      await run(env, "UPDATE users SET plan = 'free', updated_at = ? WHERE id = ?", now(), userId);
      await systemAudit(env, "billing.store_purchase_removed", { userId, previousPlan: user.plan, source, store: "google_play" });
      await notify(env, {
        userId,
        type: "billing.failed",
        title: "Your CloudGather plan changed",
        body: "The Google Play subscription is no longer active. Your account is now on the Free plan.",
        link: "/billing",
      });
    }
  }
  return { purchase, planId: mapped?.plan_id || null };
}

/* -------------------------------------------------------------- public */

storeRoutes.get("/api/stores/play/config", async (ctx) => {
  return json({
    configured: playConfigured(ctx.env),
    package_name: ctx.env.GOOGLE_PLAY_PACKAGE_NAME || null,
    products: Object.entries(playProductMap(ctx.env)).map(([productId, value]) => ({
      product_id: productId,
      plan_id: value.plan_id,
      interval: value.interval,
    })),
  });
}, { summary: "Play Billing product catalogue for the native client" });

storeRoutes.post("/api/stores/play/verify", async (ctx) => {
  const user = requireUser(ctx);
  if (!playConfigured(ctx.env)) {
    throw unavailable("Google Play purchases are not enabled on this server.", "play_not_configured");
  }
  const payload = await readJson<{ product_id?: string; purchase_token?: string }>(ctx.request);
  const productId = String(payload.product_id || "");
  const purchaseToken = String(payload.purchase_token || "");
  if (!productId || !purchaseToken) throw badRequest("product_id and purchase_token are required.", "invalid_purchase");
  if (!playProductMap(ctx.env)[productId]) throw badRequest("That product is not sold by this service.", "unknown_product");

  const { purchase, planId } = await syncPurchase(ctx.env, user.id, productId, purchaseToken, "client");
  await audit(ctx, {
    action: "billing.store_purchase_verified",
    resourceType: "subscription",
    details: { store: "google_play", product: productId, state: purchase.purchaseState },
    severity: "warning",
  });
  const fresh = await loadUserById(ctx.env, user.id);
  const entitlements = fresh ? await getEntitlements(ctx.env, fresh) : null;
  return json({
    verified: purchase.purchaseState === 1,
    purchase_state: purchase.purchaseState,
    plan_id: planId,
    user_plan: fresh?.plan || user.plan,
    entitlements: entitlements
      ? { plan: entitlements.plan.id, limits: entitlements.limits, usage: entitlements.usage, capabilities: entitlements.capabilities }
      : null,
    expiry_time: purchase.expiryTimeMillis ? new Date(Number(purchase.expiryTimeMillis)).toISOString() : null,
  });
}, { auth: true, scope: "write", rateLimit: { limit: 30, windowSeconds: 3600, by: "user" }, summary: "Verify a Google Play purchase and apply the plan" });

storeRoutes.post("/api/stores/play/restore", async (ctx) => {
  const user = requireUser(ctx);
  if (!playConfigured(ctx.env)) {
    throw unavailable("Google Play purchases are not enabled on this server.", "play_not_configured");
  }
  const payload = await readJson<{ purchases?: { product_id?: string; purchase_token?: string }[] }>(ctx.request);
  const list = Array.isArray(payload.purchases) ? payload.purchases.slice(0, 20) : [];
  const results: { product_id: string; verified: boolean; error?: string }[] = [];
  for (const item of list) {
    const productId = String(item.product_id || "");
    const purchaseToken = String(item.purchase_token || "");
    if (!productId || !purchaseToken || !playProductMap(ctx.env)[productId]) {
      results.push({ product_id: productId, verified: false, error: "unknown_product" });
      continue;
    }
    try {
      const { purchase } = await syncPurchase(ctx.env, user.id, productId, purchaseToken, "client");
      results.push({ product_id: productId, verified: purchase.purchaseState === 1 });
    } catch (error) {
      results.push({ product_id: productId, verified: false, error: error instanceof Error ? error.message : "verification_failed" });
    }
  }
  const entitlements = await getEntitlements(ctx.env, user);
  return json({
    results,
    plan: entitlements.plan.id,
    entitlements: { limits: entitlements.limits, usage: entitlements.usage, capabilities: entitlements.capabilities },
    purchases: await all(ctx.env, "SELECT id, product_id, plan_id, interval, purchase_state, acknowledged, verified_at FROM purchase_verifications WHERE user_id = ? ORDER BY created_at DESC LIMIT 20", user.id),
  });
}, { auth: true, scope: "write", rateLimit: { limit: 20, windowSeconds: 3600, by: "user" }, summary: "Restore Google Play purchases onto this account" });

/* --------------------------------------------------------- notifications */

interface PlayNotification {
  version?: string;
  packageName?: string;
  eventTimeMillis?: string;
  subscriptionNotification?: { version?: string; notificationType?: number; purchaseToken?: string; subscriptionId?: string };
  testNotification?: { version?: string };
}

/**
 * Google Pub/Sub push endpoint for Play real-time developer notifications.
 * Authenticity is established by re-reading the purchase from Google — the
 * notification body itself is treated as an untrusted hint, which is exactly
 * what Google's guidance recommends when Pub/Sub OIDC verification is not set
 * up on the server.
 */
storeRoutes.post("/api/stores/google/notifications", async (ctx) => {
  if (!playConfigured(ctx.env)) {
    throw unavailable("Google Play purchases are not enabled on this server.", "play_not_configured");
  }
  const payload = await readJson<{ message?: { data?: string; messageId?: string } }>(ctx.request).catch(() => ({}) as { message?: { data?: string } });
  const encoded = payload.message?.data;
  if (!encoded) return json({ ok: true, ignored: "no_message" });

  let notification: PlayNotification;
  try {
    notification = JSON.parse(decodeBase64Utf8(encoded)) as PlayNotification;
  } catch {
    throw badRequest("The notification payload could not be decoded.", "invalid_notification");
  }
  if (notification.testNotification) return json({ ok: true, test: true });

  const purchase = notification.subscriptionNotification;
  if (!purchase?.purchaseToken || !purchase.subscriptionId) return json({ ok: true, ignored: "unsupported_notification" });

  const row = await first<{ user_id: string }>(
    ctx.env,
    "SELECT user_id FROM purchase_verifications WHERE store = 'google_play' AND purchase_token = ?",
    purchase.purchaseToken,
  );
  if (!row) return json({ ok: true, ignored: "unknown_purchase" });
  const { purchase: verified } = await syncPurchase(ctx.env, row.user_id, purchase.subscriptionId, purchase.purchaseToken, "notification");
  return json({ ok: true, purchase_state: verified.purchaseState });
}, { maintenanceSafe: true, summary: "Google Play developer notification endpoint" });

/* ----------------------------------------------------------- admin view */

storeRoutes.get("/api/admin/purchases", async (ctx) => {
  requireAdmin(ctx);
  return json({
    configured: playConfigured(ctx.env),
    purchases: await all(
      ctx.env,
      `SELECT p.id, p.store, p.product_id, p.plan_id, p.interval, p.purchase_state, p.acknowledged, p.verified_at, p.created_at,
              u.email AS user_email, u.display_name AS user_name
         FROM purchase_verifications p JOIN users u ON u.id = p.user_id
        ORDER BY p.created_at DESC LIMIT 200`,
    ),
  });
}, { admin: true, summary: "Admin: verified store purchases" });

function decodeBase64Utf8(value: string): string {
  const binary = atob(value.replace(/-/g, "+").replace(/_/g, "/"));
  const bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
  return new TextDecoder().decode(bytes);
}
