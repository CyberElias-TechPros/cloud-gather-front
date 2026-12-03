# CloudGather

**One home for every cloud.** CloudGather is a full-stack Next.js application: a
unified workspace for browsing, organising, sharing and managing files across
every cloud-storage account you already own — plus its own managed storage, a
developer API and an admin console.

```text
Next.js (App Router)
├── React Server Components + client workspace UI   → src/app, src/client
├── REST API route handler (/api/*)                 → src/app/api, src/server/api
├── SQL database (SQLite | libSQL/Turso)            → src/server/db
└── Object storage (local disk | S3-compatible)     → src/server/storage
```

## Why it is one app

The web client, the REST API, the background jobs and the database schema all
ship from this repository as a single Next.js deployment. There is no separate
frontend origin, no CORS configuration and no second release process — the same
`/api/*` endpoints the browser calls are the ones the Android app and API-key
clients use.

## Quick start

```bash
npm ci
cp .env.example .env.local     # every value is optional
npm run dev                    # http://localhost:8080
```

That is the whole setup. On first boot the app creates `./data/cloudgather.db`,
applies the SQL migrations, and stores uploads under `./data/uploads`. The first
account registered with `ADMIN_EMAIL` becomes the administrator.

Without an email provider configured, outbound mail is queued in the
`email_outbox` table and readable from **Admin → Operations**, so sign-up,
verification and password-reset flows still work locally.

### Available scripts

| Command | What it does |
| --- | --- |
| `npm run dev` | Next.js dev server on :8080 (app + API, hot reload) |
| `npm run build` | Production build (marketing, workspace, API) |
| `npm start` | Production server on :8080 |
| `npm run typecheck` | Strict TypeScript across app, API and tests |
| `npm test` | Vitest unit + integration suite (real SQLite, real storage) |
| `npm run lint` | Next.js ESLint (Core Web Vitals) |

## Architecture

| Area | Where |
| --- | --- |
| Marketing pages (SSR, real metadata) | `src/app/(marketing)/*` → `src/client/pages/*` |
| Authentication pages | `src/app/(auth)/*`, `src/contexts/AuthContext.tsx` |
| Workspace (session-guarded on the server) | `src/app/(app)/*` |
| API route handler | `src/app/api/[[...path]]/route.ts` |
| REST implementation | `src/server/api/{routes,core,providers,billing}` |
| SQL database + migrations | `src/server/db`, `src/server/db/migrations/*.sql` |
| Object storage drivers | `src/server/storage` (local disk, S3-compatible) |
| Background jobs | `src/server/jobs`, `POST /api/internal/cron` |
| Session cookie + server guards | `src/server/auth`, `src/server/session-cookie.ts` |

The API keeps the shape it had as a standalone service: routes declare their own
metadata (`auth`, `admin`, `rateLimit`, `summary`), the OpenAPI document at
`/api/openapi.json` is generated from the router, and every endpoint remains
available to external clients under `/api/v1/…`.

### Sessions

Browsers get an HttpOnly `cloudgather_session` cookie (the same opaque token the
bearer flow issues) so pages can render authenticated on the server. API clients
keep using `Authorization: Bearer …` or `X-API-Key: cg_live_…`.

## Persistence

| Concern | Default (zero setup) | Production recommendation |
| --- | --- | --- |
| SQL | SQLite file `./data/cloudgather.db` (better-sqlite3) | libSQL/Turso via `DATABASE_URL=libsql://…` + `DATABASE_AUTH_TOKEN` |
| Objects | `./data/uploads` on disk | S3-compatible bucket (R2, B2, MinIO, AWS) via `STORAGE_DRIVER=s3` |
| Migrations | applied automatically at boot | same — idempotent, recorded in `schema_migrations` |

Text search, JSON columns and `datetime()` maths stay SQLite-compatible, so the
same migrations run locally and on Turso.

## Background jobs

The in-process scheduler (started by `src/instrumentation.ts`) drains the email
outbox and webhook retries every five minutes, runs the full maintenance pass at
03:00 UTC and the weekly digest on Mondays. Serverless hosts that do not keep a
process alive set `CRON_ENABLED=false` and call
`POST /api/internal/cron` from `vercel.json` (already configured).

## Configuration philosophy

Every integration is a capability flag. When a secret is absent the app reports
that capability as `false` through `/api/config` and the UI hides or explains the
affected flow — it never fakes success. Add the key, restart, and the feature
lights up. See `.env.example` for the full list.

Docs: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md),
[`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md), [`docs/SECURITY.md`](docs/SECURITY.md).

## Native Android application

The independent **Kotlin + Jetpack Compose** project is in
[`android/`](android/README.md). It consumes the same REST API, is **not** a
WebView, and builds APK/AAB artifacts on CI. See
[`docs/ANDROID-AUDIT.md`](docs/ANDROID-AUDIT.md).

## Validation

```bash
npm run typecheck   # strict TypeScript
npm test            # 100+ unit + integration tests
npm run build       # production build
```
