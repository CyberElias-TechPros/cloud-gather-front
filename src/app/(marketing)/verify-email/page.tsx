import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Verify your email", path: "/verify-email" });

export const dynamic = "force-dynamic";

export { default } from "@/pages/VerifyEmailPage";
