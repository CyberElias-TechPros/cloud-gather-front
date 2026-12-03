import type { Metadata } from "next";

export const dynamic = "force-dynamic";
import AuthPage from "@/pages/AuthPage";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({
  title: "Create your account",
  description: "Create a free CloudGather account and connect Google Drive, Dropbox, OneDrive, Box and S3-compatible storage.",
  path: "/register",
  noIndex: true,
});

export default function RegisterRoute() {
  return <AuthPage mode="register" />;
}
