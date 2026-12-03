"use client";

import ErrorPage from "@/pages/ErrorPage";

/** Route-level error boundary (replaces react-router's errorElement). */
export default function GlobalError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <ErrorPage onRetry={reset} />;
}
