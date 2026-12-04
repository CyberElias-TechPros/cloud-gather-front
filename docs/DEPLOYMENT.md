# Deployment

CloudGather deploys as one Next.js application. The database and object storage
are the only external services a production instance needs.

## 1. Provision persistence

### Database

| Option | `DATABASE_URL` | Notes |
| --- | --- | --- |
| Local SQLite | `file:./data/cloudgather.db` | Default; ideal for a VPS/Docker with a persistent volume |
| Turso / libSQL | `libsql://<db>-<org>.turso.io` | Recommended for Vercel; set `DATABASE_AUTH_TOKEN` |

Migrations run automatically on boot and are recorded in `schema_migrations`.
The migration files in `src/server/db/migrations` are plain SQLite, so the same
schema applies to both drivers.

### Object storage

| Option | Configuration | Notes |
| --- | --- | --- |
| Local disk | `STORAGE_DRIVER=local`, `STORAGE_DIR=data/uploads` | Requires a persistent volume |
| S3-compatible | `STORAGE_DRIVER=s3` + `S3_*` variables | R2, B2, MinIO, Wasabi, AWS, Spaces |

```bash
STORAGE_DRIVER=s3
S3_BUCKET=cloudgather
S3_REGION=auto
S3_ENDPOINT=https://<account>.r2.cloudflarestorage.com
S3_ACCESS_KEY_ID=…
S3_SECRET_ACCESS_KEY=…
S3_FORCE_PATH_STYLE=true
```

## 2. Configure the application

1. Generate an encryption key — provider credentials and TOTP secrets are
   encrypted with it: `openssl rand -base64 32` → `ENCRYPTION_KEY`.
   Rotating it invalidates stored provider tokens and 2FA secrets.
2. Set `APP_URL`, `NEXT_PUBLIC_SITE_URL` and `ALLOWED_ORIGINS` to the public
   origin.
3. Set `ADMIN_EMAIL`; the first account registered with that address becomes the
   administrator.
4. Optionally add email, social sign-in, storage-provider OAuth, Stripe and
   Turnstile keys. Every integration is a capability flag — see `.env.example`.

## 3. Deploy

### Vercel

```bash
npx vercel --prod
```

- Add the environment variables to the project (Production + Preview).
- `vercel.json` schedules the nightly maintenance pass
  (`POST /api/internal/cron?task=all`, 03:00 UTC) — the only cadence a **Hobby**
  plan accepts; Vercel rejects an entire deployment if a cron runs more often
  than daily. On **Pro** you can add the frequent outbox drain
  (`/api/internal/cron`, `*/5 * * * *`) back to the same file. Set `CRON_SECRET`
  and the scheduler sends it; Vercel Cron itself is accepted when no secret is
  set. Without a Node process alive, the in-process timer does not run.
- Set `CRON_ENABLED=false` on Vercel: the platform does not keep a Node process
  alive between requests.

### Docker / any Node host

```dockerfile
FROM node:22-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci --ignore-scripts
COPY . .
RUN npm run build

FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY --from=build /app ./
VOLUME ["/app/data"]
EXPOSE 8080
CMD ["npm", "start"]
```

The container keeps the SQLite database and uploads in `/app/data`; mount a
volume or point `DATABASE_URL` at libSQL and `STORAGE_DRIVER` at S3 instead.
The in-process scheduler runs here (`CRON_ENABLED=true`, the default).

## 4. Verify

```bash
curl https://your-host/api/ping            # process liveness, no dependencies
curl https://your-host/api/health          # {"status":"ok",…} dependency checks
curl https://your-host/api/config          # capability map, policy, plans
curl https://your-host/api/openapi.json    # generated API reference
```

Register the account named in `ADMIN_EMAIL`, open `/admin` and confirm the
dashboard shows the database and storage checks as healthy.

## Health & operations

- `GET /api/ping` — dependency-free liveness probe for load balancers
- `GET /api/health` — dependency checks (database, storage, email, encryption, billing)
- `GET /api/status` — public status payload used by `/status`
- `POST /api/internal/cron` — run queued jobs now (`?task=all` for the full pass)
- Admin → Operations — outbox, webhook deliveries, failed jobs, manual purge tools

## Android

The native client only needs the API origin. The Gradle default is
`https://cloudgather.app/api`; point it at your deployment
(`-PCLOUDGATHER_API_URL=https://your-host/api`) and the existing endpoints —
including the mobile OAuth exchange — work unchanged.
