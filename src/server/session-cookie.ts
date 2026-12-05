/**
 * Session cookie helpers.
 *
 * The API historically issued bearer tokens kept in localStorage, which works
 * for the API-key clients and the native Android app but is not appropriate for
 * a server-rendered app. The Next.js frontend therefore also mirrors the token
 * into an HttpOnly cookie on every authenticated request; the session cookie is
 * only *read* when no Authorization / X-API-Key header is present, so API
 * clients keep working unchanged.
 *
 * The API stays stateless — the cookie carries the same opaque session token as
 * the bearer flow, it is never trusted without the database check.
 */
import "server-only";

export const SESSION_COOKIE = "cloudgather_session";

const MAX_AGE_SECONDS = 60 * 60 * 24 * 90;

export function readSessionCookie(request: Request): string | null {
  const header = request.headers.get("cookie");
  if (!header) return null;
  for (const pair of header.split(";")) {
    const index = pair.indexOf("=");
    if (index < 0) continue;
    const name = pair.slice(0, index).trim();
    if (name !== SESSION_COOKIE) continue;
    const raw = pair.slice(index + 1).trim();
    try {
      return decodeURIComponent(raw) || null;
    } catch {
      return raw || null;
    }
  }
  return null;
}

function cookieAttributes(): string {
  const secure = process.env.NODE_ENV === "production" || process.env.APP_URL?.startsWith("https://");
  return `Path=/; HttpOnly; SameSite=Lax; Max-Age=${MAX_AGE_SECONDS}${secure ? "; Secure" : ""}`;
}

/** Set-Cookie value that stores `token` as the session cookie. */
export const sessionCookie = (token: string) => `${SESSION_COOKIE}=${encodeURIComponent(token)}; ${cookieAttributes()}`;

/** Set-Cookie value that clears the session cookie. */
export const clearSessionCookie = () => `${SESSION_COOKIE}=; ${cookieAttributes().replace(/Max-Age=\d+/, "Max-Age=0")}`;
