import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Providers", path: "/providers", noIndex: true });

export { default } from "@/pages/ProvidersPage";
