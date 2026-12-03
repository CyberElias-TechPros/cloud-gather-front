import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "API keys", path: "/api-keys", noIndex: true });

export { default } from "@/pages/ApiKeysPage";
