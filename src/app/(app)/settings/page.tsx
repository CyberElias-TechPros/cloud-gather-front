import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Settings", path: "/settings", noIndex: true });

export { default } from "@/pages/SettingsPage";
