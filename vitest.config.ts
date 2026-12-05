import { defineConfig } from "vitest/config";
import path from "node:path";
import react from "@vitejs/plugin-react-swc";

/**
 * Unit tests for the client components and the API core. The database layer is
 * exercised against a real in-memory SQLite instance (better-sqlite3), so the
 * tests run the same SQL that production runs.
 */
export default defineConfig({
  resolve: {
    alias: {
      "@": path.resolve(__dirname, "./src/client"),
      "@/server": path.resolve(__dirname, "./src/server"),
    },
  },
  plugins: [react()],
  test: {
    // API/database/storage tests run on Node; client component tests run in
    // jsdom via the directory mapping below.
    environment: "node",
    environmentMatchGlobs: [
      ["src/client/**", "jsdom"],
      ["src/server/storage/__tests__/**", "node"],
    ],
    alias: {
      // The `server-only` guard is a build-time marker, not runtime behaviour.
      "server-only": path.resolve(__dirname, "./src/server/test-stubs/server-only.ts"),
    },
    globals: false,
    setupFiles: ["./src/client/test/setup.ts"],
    include: ["src/client/**/*.test.{ts,tsx}", "src/server/**/*.test.ts", "src/server/**/__tests__/*.test.ts"],
    server: { deps: { external: ["@libsql/client", "better-sqlite3"] } },
    css: false,
    env: {
      NEXT_PUBLIC_API_URL: "http://localhost:8080/api",
      NEXT_PUBLIC_SITE_URL: "http://localhost:8080",
    },
  },
  esbuild: { jsx: "automatic" },
});
