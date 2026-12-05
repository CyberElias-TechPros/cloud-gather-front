import type { Metadata } from "next";

export const dynamic = "force-dynamic";
import AuthPage from "@/pages/AuthPage";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({
  title: "Sign in",
  description: "Sign in to CloudGather to reach every connected cloud from one dashboard.",
  path: "/login",
  noIndex: true,
});

export default function LoginRoute() {
  return <AuthPage mode="login" />;
}
