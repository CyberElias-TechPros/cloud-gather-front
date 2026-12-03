import "server-only";
/**
 * Server-side session lookup for pages and layouts.
 *
 * The API issues an opaque session token (also mirrored into an HttpOnly
 * cookie). Pages read that cookie, resolve the user straight from the database
 * and hand the result to the client AuthProvider as initial state — so the
 * first paint is already authenticated and there is no login-page flash.
 */
import { cookies } from "next/headers";
import { db, databaseReady } from "@/server/db";
import { sha256Hex } from "@/server/api/core/crypto";
import type { Env } from "@/server/api/env";
import { getEnv } from "@/server/runtime";
import { SESSION_COOKIE } from "@/server/session-cookie";

export interface SessionUser {
  id: string;
  email: string;
  display_name: string | null;
  avatar_url: string | null;
  role: string;
  status: string;
  plan: string;
  settings: Record<string, unknown>;
  email_verified: boolean;
  email_verified_at: string | null;
  two_factor_enabled: boolean;
  onboarded: boolean;
  created_at: string;
}

interface SessionRow {
  user_id: string;
  email: string;
  display_name: string | null;
  avatar_url: string | null;
  role: string;
  status: string;
  plan: string;
  settings: string | null;
  email_verified_at: string | null;
  totp_enabled_at: string | null;
  onboarded_at: string | null;
  created_at: string;
}

function toUser(row: SessionRow): SessionUser {
  let settings: Record<string, unknown> = {};
  try {
    settings = JSON.parse(row.settings || "{}") as Record<string, unknown>;
  } catch {
    settings = {};
  }
  return {
    id: row.user_id,
    email: row.email,
    display_name: row.display_name,
    avatar_url: row.avatar_url,
    role: row.role,
    status: row.status,
    plan: row.plan || "free",
    settings,
    email_verified: Boolean(row.email_verified_at),
    email_verified_at: row.email_verified_at,
    two_factor_enabled: Boolean(row.totp_enabled_at),
    onboarded: Boolean(row.onboarded_at),
    created_at: row.created_at,
  };
}

/** Resolves the signed-in user for the current request, or null. */
export async function getSessionUser(): Promise<SessionUser | null> {
  const token = (await cookies()).get(SESSION_COOKIE)?.value;
  if (!token) return null;
  await databaseReady();

  const row = await db
    .prepare(
      `SELECT s.user_id, u.email, u.display_name, u.avatar_url, u.role, u.status, u.plan, u.settings,
              u.email_verified_at, u.totp_enabled_at, u.onboarded_at, u.created_at
         FROM sessions s JOIN users u ON u.id = s.user_id
        WHERE s.token_hash = ? AND s.revoked_at IS NULL AND datetime(s.expires_at) > datetime('now')`,
    )
    .bind(await sha256Hex(token))
    .first<SessionRow>();

  if (!row || row.status === "suspended") return null;
  return toUser(row);
}

export const userIsAdmin = (user: SessionUser | null) => user?.role === "admin";

/** Runtime env for server components that need capabilities. */
export function serverEnv(): Env {
  return getEnv();
}
