import { AuthLayout } from "@/components/layout/AuthLayout";

/** Authentication surfaces (sign in, register, reset, OAuth callback). */
export default function AuthGroupLayout({ children }: { children: React.ReactNode }) {
  return <AuthLayout>{children}</AuthLayout>;
}
