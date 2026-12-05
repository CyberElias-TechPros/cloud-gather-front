# Architecture

CloudGather is a single, full-stack **Next.js (App Router)** application deployed
to Vercel (or any Node.js host). The marketing site, the authenticated workspace,
the REST API, the SQL database and object storage all live in this repository.

```text
Browser ──HTTPS──► Next.js
                     ├── React Server Components (src/app, layouts, metadata)
                     ├── Client workspace  (src/client, TanStack Query)
                     └── /api/* route handler ──► REST router (src/server/api)
                                                     ├──► SQL database (SQLite | libSQL)
                                                     ├──► Object storage (disk | S3)
                                                     └──► Provider APIs (Drive, Dropbox, OneDrive, Box, S3…)
Android app / API-key clients ──HTTPS──► same /api/* endpoints
```

## Request flow

1. **Pages.** Route segments under `src/app` are thin adapters that export
   metadata (server-rendered `<title>`, canonical URL, Open Graph) and the page
   component from `src/client/pages`. Marketing routes render inside
   `(marketing)/layout.tsx`; workspace routes render inside `(app)/layout.tsx`,
   which resolves the session on the server and redirects anonymous visitors to
   `/login` before any protected HTML is sent.
2. **API.** Every `/api/*` request is handled by
   `src/app/api/[[...path]]/route.ts`, which rebuilds the canonical URL and hands
   a standard `Request` to `src/server/api/index.ts`. That module owns CORS,
   security headers, request IDs, error envelopes and the OpenAPI document.
3. **Database.** `src/server/runtime.ts` builds the environment object once per
   process (DB, storage, optional KV, configuration) and applies pending
   migrations before the first request completes.

## Layout

| Path | Responsibility |
| --- | --- |
| `src/app/api/[[...path]]/route.ts` | Next.js adapter for the entire REST API |
| `src/app/api/ping/route.ts` | Dependency-free liveness probe (outside the router) |
| `src/app/api/internal/cron/route.ts` | Scheduled job entry point (secret/Vercel Cron) |
| `src/server/api/index.ts` | Composed router, CORS, error envelope, OpenAPI |
| `src/server/api/env.ts` | Typed configuration and the `capabilities()` map |
| `src/server/api/core/*` | Auth, sessions, crypto, rate limiting, email, validation, audit, notifications |
| `src/server/api/routes/*` | One module per resource: system, auth, social, mobile, profile, uploads, shares, providers, files, api keys, webhooks, notifications, activity, billing, contact, blog, admin |
| `src/server/api/providers/*` | One adapter per storage backend behind a shared interface |
| `src/server/api/billing/*` | Plan catalogue and the Stripe integration |
| `src/server/api/cron/scheduled.ts` | Outbox flush, token refresh, webhook retries, purges, digests |
| `src/server/db/*` | Portable SQL layer: better-sqlite3 (local) and libSQL/Turso (hosted) |
| `src/server/db/migrations/*.sql` | Ordered, idempotent schema + seed migrations |
| `src/server/storage/*` | FileStorage contract + local-disk and S3-compatible drivers |
| `src/server/auth/session.ts` | Server-side session lookup for page guards |
| `src/server/jobs/*` | In-process scheduler (queues + maintenance cadence) |
| `src/server/session-cookie.ts` | HttpOnly session cookie helpers |
| `src/client/lib/navigation.tsx` | App Router navigation primitives (`Link`, `NavLink`, `useNavigate`, `useParams`, `useSearchParams`) |
| `src/client/lib/api.ts` | Fetch wrapper: same-origin base URL, credentials, typed errors, progress, downloads |
| `src/client/services/*` | One typed module per API area — components never call `fetch` directly |
| `src/client/pages/*` | One component per route (rendered by the segments in `src/app`) |

## Sessions

The API issues an opaque session token, stored hashed in `sessions`. Browser
sign-ins additionally receive it as an HttpOnly `cloudgather_session` cookie, so:

- server components can resolve the user directly from the database
  (`src/server/auth/session.ts`), rendering authenticated pages on the first
  response with no client-side flash;
- the client `AuthContext` hydrates from that state and validates it in the
  background;
- API clients keep using `Authorization: Bearer …` or `X-API-Key`, and the cookie
  is only consulted when neither header is present.

## Background work

`src/instrumentation.ts` starts `src/server/jobs/scheduler.ts` once per Node
process. The timer calls `POST /api/internal/cron`, keeping the instrumentation
bundle free of native database modules:

| Cadence | Work |
| --- | --- |
| every 5 minutes | email outbox flush, webhook retries, stale upload cleanup |
| daily 03:00 UTC | trash purge, account deletion, ephemera, provider quotas, storage warnings |
| Monday 08:00 UTC | weekly digest |

On serverless hosts set `CRON_ENABLED=false`: functions are short-lived request
scopes, so the timer never accumulates and `vercel.json` schedules the same
endpoint instead. The scheduled entry there is the daily full pass
(`?task=all`, 03:00 UTC) — the only cadence a Vercel Hobby plan accepts. On a Pro
plan you can add the frequent outbox drain back:

```json
{ "path": "/api/internal/cron", "schedule": "*/5 * * * *" }
```

## Conventions

- Migrations are append-only and idempotent; `schema_migrations` records them.
- Only `src/server/**` may touch the database or storage (`server-only` marked).
- Every API route declares `auth`, `admin`, `scope`, `rateLimit` and `summary`
  metadata, so the OpenAPI document cannot drift from the implementation.
- Errors use one envelope: `{ error: { message, code, status, requestId } }`.
