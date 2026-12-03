import type { Metadata } from "next";

export const dynamic = "force-dynamic";
import AuthCallbackPage from "@/pages/AuthCallbackPage";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Signing you in", path: "/auth/callback", noIndex: true });

export default AuthCallbackPage;
