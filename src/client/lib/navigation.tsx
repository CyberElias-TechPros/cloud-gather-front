"use client";

/**
 * Drop-in replacement for the pieces of `react-router-dom` the CloudGather UI
 * used, backed by the Next.js App Router.
 *
 * Keeping the same primitives (`Link`, `NavLink`, `useNavigate`,
 * `useSearchParams`, `useParams`, …) meant the UI could move to Next.js without
 * rewriting every page — while gaining server rendering, prefetching and the
 * App Router's client-side cache underneath.
 */
"use client";

import React from "react";
import NextLink from "next/link";
import { usePathname, useRouter, useSearchParams as useNextSearchParams } from "next/navigation";
import { cn } from "@/lib/utils";

type NavigateOptions = {
  replace?: boolean;
  state?: Record<string, unknown>;
  /** Kept for API parity with react-router; Next ignores it. */
  preventScrollReset?: boolean;
  relative?: string;
};

export interface LinkProps extends Omit<React.AnchorHTMLAttributes<HTMLAnchorElement>, "href"> {
  to: string;
  replace?: boolean;
  state?: Record<string, unknown>;
  prefetch?: boolean;
}

/** `<Link to="…">` — same call sites as before, real Next.js navigation now. */
export const Link = React.forwardRef<HTMLAnchorElement, LinkProps>(
  ({ to, replace, state, prefetch, ...props }, ref) => (
    <NextLink
      ref={ref}
      href={to}
      replace={replace}
      prefetch={prefetch as boolean | undefined}
      // Preserve the react-router habit of passing the requested page along.
      onClick={(event) => {
        if (typeof window !== "undefined" && state) {
          try {
            window.sessionStorage.setItem("cg:nav-state", JSON.stringify({ to, state }));
          } catch {
            /* storage unavailable */
          }
        }
        props.onClick?.(event);
      }}
      {...props}
    />
  ),
);
Link.displayName = "Link";

export interface NavLinkProps extends Omit<LinkProps, "className" | "style"> {
  className?: string | ((args: { isActive: boolean; isPending: boolean }) => string);
  style?: React.CSSProperties | ((args: { isActive: boolean; isPending: boolean }) => React.CSSProperties);
  end?: boolean;
}

/** Active-aware link (header/footer/sidebar navigation). */
export const NavLink = React.forwardRef<HTMLAnchorElement, NavLinkProps>(
  ({ className, style, end = false, to, ...props }, ref) => {
    const pathname = usePathname() || "/";
    const target = to.split("?")[0];
    const isActive = end ? pathname === target : pathname === target || pathname.startsWith(`${target}/`);
    return (
      <Link
        ref={ref}
        to={to}
        aria-current={isActive ? "page" : undefined}
        className={typeof className === "function" ? className({ isActive, isPending: false }) : className}
        style={typeof style === "function" ? style({ isActive, isPending: false }) : style}
        {...props}
      />
    );
  },
);
NavLink.displayName = "NavLink";

interface NavigateFn {
  (to: string | number, options?: NavigateOptions): void;
}

/**
 * react-router's navigate signature: `navigate(path)`, `navigate(path, { replace })`,
 * `navigate(-1)` for history back.
 */
export function useNavigate(): NavigateFn {
  const router = useRouter();
  return React.useCallback<NavigateFn>(
    (to, options) => {
      if (typeof to === "number") {
        if (to < 0) router.back();
        else router.forward();
        return;
      }
      if (options?.state && typeof window !== "undefined") {
        try {
          window.sessionStorage.setItem("cg:nav-state", JSON.stringify({ to, state: options.state }));
        } catch {
          /* ignore */
        }
      }
      if (options?.replace) router.replace(to);
      else router.push(to);
    },
    [router],
  );
}

/** Declarative redirect (react-router `<Navigate>`). */
export const Navigate: React.FC<{ to: string; replace?: boolean; state?: Record<string, unknown> }> = ({ to, replace = true }) => {
  const router = useRouter();
  React.useEffect(() => {
    if (replace) router.replace(to);
    else router.push(to);
  }, [router, to, replace]);
  return null;
};

export function useLocation() {
  const pathname = usePathname() || "/";
  const searchParams = useNextSearchParams();
  const search = searchParams?.toString() ? `?${searchParams.toString()}` : "";
  return React.useMemo(
    () => ({
      pathname,
      search,
      hash: typeof window !== "undefined" ? window.location.hash : "",
      state: readNavState(pathname),
      key: pathname + search,
    }),
    [pathname, search],
  );
}

function readNavState(pathname: string): unknown {
  if (typeof window === "undefined") return null;
  try {
    const raw = window.sessionStorage.getItem("cg:nav-state");
    if (!raw) return null;
    const parsed = JSON.parse(raw) as { to?: string; state?: unknown };
    return parsed.to === pathname || parsed.to?.split("?")[0] === pathname ? parsed.state ?? null : null;
  } catch {
    return null;
  }
}

/**
 * Dynamic route params. Every dynamic segment of this app is a single value
 * (`/blog/[slug]`, `/files/[folderId]`, `/l/[token]`), so `useParams()` derives
 * them from the pathname — no provider needed and it works during SSR.
 */
export function useParams<T extends Record<string, string | undefined> = Record<string, string>>(): T {
  const pathname = usePathname() || "/";
  return React.useMemo(() => {
    const parts = pathname.split("/").filter(Boolean);
    const params: Record<string, string> = {};
    if (parts[0] === "blog" && parts[1]) params.slug = decodeURIComponent(parts[1]);
    if (parts[0] === "files" && parts[1]) params.folderId = decodeURIComponent(parts[1]);
    if ((parts[0] === "l" || parts[0] === "s") && parts[1]) params.token = decodeURIComponent(parts[1]);
    return params as T;
  }, [pathname]);
}

/** URL search params with the react-router setter shape. */
export function useSearchParams(): [URLSearchParams, (next: URLSearchParams | Record<string, string>, options?: { replace?: boolean }) => void] {
  const searchParams = useNextSearchParams();
  const router = useRouter();
  const pathname = usePathname() || "/";

  const set = React.useCallback(
    (next: URLSearchParams | Record<string, string>, options?: { replace?: boolean }) => {
      const params = next instanceof URLSearchParams ? new URLSearchParams(next) : new URLSearchParams(next);
      const query = params.toString();
      const url = query ? `${pathname}?${query}` : pathname;
      if (options?.replace) router.replace(url);
      else router.push(url);
    },
    [pathname, router],
  );

  return [new URLSearchParams(searchParams?.toString() || ""), set];
}

/** Kept for compatibility: App Router scrolls on navigation by default. */
export const ScrollRestoration: React.FC = () => null;

export { cn };

/**
 * Error helpers. With the App Router the nearest boundary (`error.tsx`)
 * receives the error as a prop; these stay for components shared with the old
 * router-based tests and error page.
 */
export function useRouteError(): unknown {
  return null;
}

export function isRouteErrorResponse(error: unknown): error is { status: number; statusText?: string; data?: unknown } {
  return Boolean(error && typeof error === "object" && "status" in error);
}
