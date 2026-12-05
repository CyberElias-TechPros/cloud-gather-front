import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Shared link", noIndex: true });

export const dynamic = "force-dynamic";

export { default } from "@/pages/PublicLinkPage";
