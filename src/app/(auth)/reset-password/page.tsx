import type { Metadata } from "next";

export const dynamic = "force-dynamic";
import ResetPasswordPage from "@/pages/ResetPasswordPage";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({
  title: "Reset your password",
  description: "Request a password reset link or choose a new password for your CloudGather account.",
  path: "/reset-password",
  noIndex: true,
});

export default ResetPasswordPage;
