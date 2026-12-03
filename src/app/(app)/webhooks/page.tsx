import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Webhooks", path: "/webhooks", noIndex: true });

export { default } from "@/pages/WebhooksPage";
