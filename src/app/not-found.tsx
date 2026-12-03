import type { Metadata } from "next";
import { Suspense } from "react";
import NotFound from "@/pages/NotFound";

export const metadata: Metadata = {
  title: "Page not found",
  robots: { index: false, follow: false },
};

/**
 * Root 404. The page reads the URL (useSearchParams) so it is wrapped in a
 * Suspense boundary, as required for statically exported route shells.
 */
export default function NotFoundRoute() {
  return (
    <Suspense fallback={null}>
      <NotFound />
    </Suspense>
  );
}
