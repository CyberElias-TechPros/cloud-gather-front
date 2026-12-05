/**
 * Test double for `next/navigation` (used only by Vitest).
 *
 * Next's App Router hooks expect a real router context; component tests render
 * in isolation, so these hooks are replaced with inert, faithful stand-ins.
 */
import React from "react";

export const usePathname = () => "/";
export const useSearchParams = () => new URLSearchParams();
export const useParams = () => ({}) as Record<string, string>;
export const useRouter = () => ({
  push: () => undefined,
  replace: () => undefined,
  back: () => undefined,
  forward: () => undefined,
  refresh: () => undefined,
  prefetch: () => undefined,
});
export const redirect = () => undefined;
export const notFound = () => undefined;

export const Link = React.forwardRef<HTMLAnchorElement, React.ComponentProps<"a"> & { href: string }>(
  ({ href, children, ...props }, ref) => (
    <a ref={ref} href={href} {...props}>
      {children}
    </a>
  ),
);
Link.displayName = "NextLink";
export default Link;
