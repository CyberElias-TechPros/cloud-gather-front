import type { NextConfig } from "next";

/**
 * CloudGather is a full-stack Next.js application:
 *   • marketing + workspace UI in `src/app` (App Router, React Server Components)
 *   • the complete REST API in `src/app/api/[[...path]]/route.ts`
 *   • SQL persistence in `src/server/db` (SQLite local, libSQL/Turso remote)
 *   • object storage in `src/server/storage` (local disk, S3-compatible)
 *
 * The database (better-sqlite3) and hosted-libSQL client are native/server-only
 * packages; `serverExternalPackages` keeps them out of the webpack bundle so the
 * Node loader can require their platform bindings at runtime.
 */
const nextConfig: NextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  serverExternalPackages: ["better-sqlite3", "@libsql/client"],
  outputFileTracingIncludes: {
    // Migrations are read from disk at boot; make sure they ship with the build.
    "/api/**/*": ["./src/server/db/migrations/**/*.sql"],
    "/**/*": ["./src/server/db/migrations/**/*.sql"],
  },
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "X-Frame-Options", value: "DENY" },
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
        ],
      },
    ];
  },
};

export default nextConfig;
