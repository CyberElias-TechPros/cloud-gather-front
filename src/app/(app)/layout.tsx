import { protectedPage } from "@/components/layout/ProtectedShell";

/**
 * Authenticated workspace. Runs the session guard server-side (redirect to
 * /login before any workspace HTML is sent) and provides the app chrome.
 * `admin` routes nest another guard, see `(app)/admin/layout.tsx`.
 */
export default async function AppGroupLayout({ children }: { children: React.ReactNode }) {
  return protectedPage(children);
}
