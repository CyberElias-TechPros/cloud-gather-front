import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Privacy policy", path: "/privacy" });

export { default } from "@/pages/PrivacyPage";
