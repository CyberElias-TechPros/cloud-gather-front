import { FlatCompat } from "@eslint/eslintrc";
import path from "node:path";

const compat = new FlatCompat({ baseDirectory: path.dirname(new URL(import.meta.url).pathname) });

/**
 * Next.js lint preset (Core Web Vitals), scoped to application code.
 * Generated output, dependencies and the Android project are ignored.
 */
export default [
  ...compat.extends("next/core-web-vitals"),
  {
    ignores: [".next/**", "node_modules/**", "android/**", "data/**", "next-env.d.ts"],
  },
  {
    rules: {
      // Legacy client pages occasionally use `<img>` for provider avatars and
      // previews that are authenticated blobs — Next/Image cannot fetch them.
      "@next/next/no-img-element": "off",
      "react-hooks/exhaustive-deps": "warn",
      // Content copy is authored directly in JSX; apostrophes and quotes are
      // rendered correctly without HTML entities.
      "react/no-unescaped-entities": "off",
    },
  },
];
