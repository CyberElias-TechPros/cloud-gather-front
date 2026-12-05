/**
 * Request-independent runtime pieces — the configuration object every API
 * route receives, built from environment variables and warm singletons.
 *
 * Kept separate from the route handler so background jobs (cron), scripts and
 * tests can build the same environment without going through HTTP.
 */
import "server-only";
import type { Env } from "./api/env";
import { db, databaseReady } from "./db";
import { storage } from "./storage";
import { createKv } from "./kv";

/** Variables that are public by design and may be exposed through /api/config. */
export const PUBLIC_ENV_KEYS = ["APP_URL", "API_URL", "ENVIRONMENT", "TURNSTILE_SITE_KEY"] as const;

export function buildEnv(): Env {
  return {
    DB: db,
    FILES: storage,
    KV: createKv(),
    ALLOWED_ORIGINS: process.env.ALLOWED_ORIGINS || "",
    APP_URL: process.env.APP_URL,
    API_URL: process.env.API_URL,
    ENVIRONMENT: process.env.ENVIRONMENT,
    SESSION_TTL_DAYS: process.env.SESSION_TTL_DAYS,
    ADMIN_EMAIL: process.env.ADMIN_EMAIL,
    ENCRYPTION_KEY: process.env.ENCRYPTION_KEY,

    EMAIL_PROVIDER: process.env.EMAIL_PROVIDER,
    RESEND_API_KEY: process.env.RESEND_API_KEY,
    POSTMARK_TOKEN: process.env.POSTMARK_TOKEN,
    SENDGRID_API_KEY: process.env.SENDGRID_API_KEY,
    FROM_EMAIL: process.env.FROM_EMAIL,
    FROM_NAME: process.env.FROM_NAME,
    SUPPORT_EMAIL: process.env.SUPPORT_EMAIL,

    GOOGLE_CLIENT_ID: process.env.GOOGLE_CLIENT_ID,
    GOOGLE_CLIENT_SECRET: process.env.GOOGLE_CLIENT_SECRET,
    GITHUB_CLIENT_ID: process.env.GITHUB_CLIENT_ID,
    GITHUB_CLIENT_SECRET: process.env.GITHUB_CLIENT_SECRET,
    MICROSOFT_CLIENT_ID: process.env.MICROSOFT_CLIENT_ID,
    MICROSOFT_CLIENT_SECRET: process.env.MICROSOFT_CLIENT_SECRET,
    MICROSOFT_TENANT: process.env.MICROSOFT_TENANT,

    GOOGLE_DRIVE_CLIENT_ID: process.env.GOOGLE_DRIVE_CLIENT_ID,
    GOOGLE_DRIVE_CLIENT_SECRET: process.env.GOOGLE_DRIVE_CLIENT_SECRET,
    DROPBOX_CLIENT_ID: process.env.DROPBOX_CLIENT_ID,
    DROPBOX_CLIENT_SECRET: process.env.DROPBOX_CLIENT_SECRET,
    ONEDRIVE_CLIENT_ID: process.env.ONEDRIVE_CLIENT_ID,
    ONEDRIVE_CLIENT_SECRET: process.env.ONEDRIVE_CLIENT_SECRET,
    ONEDRIVE_TENANT: process.env.ONEDRIVE_TENANT,
    BOX_CLIENT_ID: process.env.BOX_CLIENT_ID,
    BOX_CLIENT_SECRET: process.env.BOX_CLIENT_SECRET,

    STRIPE_SECRET_KEY: process.env.STRIPE_SECRET_KEY,
    STRIPE_WEBHOOK_SECRET: process.env.STRIPE_WEBHOOK_SECRET,
    STRIPE_PRICE_PRO_MONTHLY: process.env.STRIPE_PRICE_PRO_MONTHLY,
    STRIPE_PRICE_PRO_YEARLY: process.env.STRIPE_PRICE_PRO_YEARLY,
    STRIPE_PRICE_TEAM_MONTHLY: process.env.STRIPE_PRICE_TEAM_MONTHLY,
    STRIPE_PRICE_TEAM_YEARLY: process.env.STRIPE_PRICE_TEAM_YEARLY,
    BILLING_PORTAL_RETURN_PATH: process.env.BILLING_PORTAL_RETURN_PATH,

    TURNSTILE_SECRET_KEY: process.env.TURNSTILE_SECRET_KEY,
    TURNSTILE_SITE_KEY: process.env.TURNSTILE_SITE_KEY,
    SENTRY_DSN: process.env.SENTRY_DSN,
    LOG_LEVEL: process.env.LOG_LEVEL,
  };
}

const globalForRuntime = globalThis as unknown as { __cloudgatherEnv?: Env; __cloudgatherReady?: Promise<void> };

/** The process-wide environment object (DB + object storage + config). */
export function getEnv(): Env {
  return globalForRuntime.__cloudgatherEnv ?? (globalForRuntime.__cloudgatherEnv = buildEnv());
}

/** Resolves once migrations have been applied. Every API request awaits it. */
export function runtimeReady(): Promise<void> {
  return globalForRuntime.__cloudgatherReady ?? (globalForRuntime.__cloudgatherReady = databaseReady());
}

export { db, storage };
