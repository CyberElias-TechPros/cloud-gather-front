/**
 * Store-side purchase verification for native builds.
 *
 * Google Play purchases are verified **server-side** against the Play
 * Developer API before any entitlement is granted. That needs a service
 * account with the `androidpublisher` scope; when the credentials are absent
 * this module reports the capability as `false` and the API refuses to grant
 * anything — it never trusts a client-supplied receipt.
 *
 * Config (all optional env values):
 *   GOOGLE_PLAY_PACKAGE_NAME     e.g. com.cloudgather.app
 *   GOOGLE_PLAY_SERVICE_ACCOUNT_JSON  the service-account key JSON (string)
 *   GOOGLE_PLAY_PLAN_MAP         JSON: {"pro_monthly": {"plan":"pro","interval":"monthly"}, ...}
 */
import type { Env } from "../env";
import { HttpError, unavailable } from "./http";

export interface PlayProduct {
  plan_id: string;
  interval: "monthly" | "yearly";
}

export interface PlaySubscriptionPurchase {
  purchaseToken: string;
  productId: string;
  /** 0 unspecified, 1 active, 2 canceled, 3 paused, 4 pending */
  purchaseState: number;
  expiryTimeMillis?: string;
  acknowledgementState?: number;
  orderId?: string;
  autoRenewing?: boolean;
}

export const playConfigured = (env: Env) =>
  Boolean(env.GOOGLE_PLAY_PACKAGE_NAME && env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON);

export function playProductMap(env: Env): Record<string, PlayProduct> {
  if (!env.GOOGLE_PLAY_PLAN_MAP) return {};
  try {
    const parsed = JSON.parse(env.GOOGLE_PLAY_PLAN_MAP) as Record<string, { plan?: string; interval?: string }>;
    const out: Record<string, PlayProduct> = {};
    for (const [productId, value] of Object.entries(parsed)) {
      const plan = String(value?.plan || "");
      const interval = value?.interval === "yearly" ? "yearly" : "monthly";
      if (["free", "pro", "team", "enterprise"].includes(plan) && plan !== "free") {
        out[productId] = { plan_id: plan, interval };
      }
    }
    return out;
  } catch {
    return {};
  }
}

interface GoogleToken {
  access_token: string;
  expires_at: number;
}
const tokenCache = new Map<string, GoogleToken>();

/** Signs a service-account JWT and exchanges it for a short-lived access token. */
async function googleAccessToken(env: Env): Promise<string> {
  if (!playConfigured(env)) throw unavailable("Google Play billing verification is not configured.", "play_not_configured");
  let credentials: { client_email?: string; private_key?: string } = {};
  try {
    credentials = JSON.parse(env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON || "{}");
  } catch {
    throw unavailable("GOOGLE_PLAY_SERVICE_ACCOUNT_JSON is not valid JSON.", "play_not_configured");
  }
  if (!credentials.client_email || !credentials.private_key) {
    throw unavailable("The Play service account needs client_email and private_key.", "play_not_configured");
  }

  const cacheKey = `${credentials.client_email}:${env.GOOGLE_PLAY_PACKAGE_NAME}`;
  const cached = tokenCache.get(cacheKey);
  if (cached && cached.expires_at > Date.now() + 30_000) return cached.access_token;

  const now = Math.floor(Date.now() / 1000);
  const header = base64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = base64url(
    JSON.stringify({
      iss: credentials.client_email,
      scope: "https://www.googleapis.com/auth/androidpublisher",
      aud: "https://oauth2.googleapis.com/token",
      iat: now,
      exp: now + 3600,
    }),
  );
  const signature = await rsaSign(credentials.private_key, `${header}.${claims}`);
  const assertion = `${header}.${claims}.${signature}`;

  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }).toString(),
  });
  const payload = (await response.json()) as { access_token?: string; expires_in?: number; error_description?: string };
  if (!response.ok || !payload.access_token) {
    throw new HttpError(502, payload.error_description || "Google rejected the Play verification credentials.", "play_auth_failed");
  }
  tokenCache.set(cacheKey, { access_token: payload.access_token, expires_at: Date.now() + (payload.expires_in ?? 3600) * 1000 });
  return payload.access_token;
}

/** Fetches the canonical purchase record from Google — the only trusted source. */
export async function getPlaySubscription(env: Env, productId: string, purchaseToken: string): Promise<PlaySubscriptionPurchase> {
  const accessToken = await googleAccessToken(env);
  const packageName = encodeURIComponent(env.GOOGLE_PLAY_PACKAGE_NAME || "");
  const url =
    `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${packageName}` +
    `/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
  const response = await fetch(url, { headers: { authorization: `Bearer ${accessToken}` } });
  const payload = (await response.json()) as {
    subscriptionState?: string;
    lineItems?: { productId?: string; expiryTime?: string }[];
    acknowledgementState?: string;
    latestOrderId?: string;
    error?: { message?: string };
  };
  if (!response.ok) {
    throw new HttpError(
      response.status === 404 ? 404 : 502,
      payload.error?.message || "Google could not verify this purchase.",
      "purchase_not_verified",
    );
  }
  const line = payload.lineItems?.[0];
  const state = payload.subscriptionState || "SUBSCRIPTION_STATE_UNSPECIFIED";
  const purchaseState = state === "SUBSCRIPTION_STATE_ACTIVE" ? 1 : state === "SUBSCRIPTION_STATE_CANCELED" ? 2 : state === "SUBSCRIPTION_STATE_PAUSED" ? 3 : state === "SUBSCRIPTION_STATE_PENDING" ? 4 : 0;
  return {
    purchaseToken,
    productId: line?.productId || productId,
    purchaseState,
    expiryTimeMillis: line?.expiryTime ? String(Date.parse(line.expiryTime)) : undefined,
    acknowledgementState: payload.acknowledgementState === "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED" ? 1 : 0,
    orderId: payload.latestOrderId,
  };
}

/** Acknowledges a verified purchase so Google stops refunding it automatically. */
export async function acknowledgePlaySubscription(env: Env, productId: string, purchaseToken: string): Promise<void> {
  const accessToken = await googleAccessToken(env);
  const packageName = encodeURIComponent(env.GOOGLE_PLAY_PACKAGE_NAME || "");
  const url =
    `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${packageName}` +
    `/purchases/subscriptions/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(purchaseToken)}:acknowledge`;
  const response = await fetch(url, {
    method: "POST",
    headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/json" },
    body: "{}",
  });
  if (!response.ok && response.status !== 409) {
    throw new HttpError(502, "The purchase was verified but could not be acknowledged with Google.", "acknowledge_failed");
  }
}

/* --------------------------------------------------------------- helpers */

function base64url(input: string): string {
  const bytes = new TextEncoder().encode(input);
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** RSASSA-PKCS1-v1_5 / SHA-256 via WebCrypto — available in Node 18+ and Workers. */
async function rsaSign(pem: string, data: string): Promise<string> {
  const body = pem
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s+/g, "");
  const raw = Uint8Array.from(atob(body), (char) => char.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8",
    raw.buffer as ArrayBuffer,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(data));
  let binary = "";
  for (const byte of new Uint8Array(signature)) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
