import { adminGuard } from "@/components/layout/ProtectedShell";

/**
 * Admin console: the parent `(app)` layout already renders the workspace chrome,
 * so this segment only enforces the administrator role server-side (anon → /login,
 * non-admin → /dashboard) before any admin HTML is streamed.
 */
export default async function AdminGroupLayout({ children }: { children: React.ReactNode }) {
  return adminGuard(children);
}
