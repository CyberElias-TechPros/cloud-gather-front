import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Notifications", path: "/notifications", noIndex: true });

export { default } from "@/pages/NotificationsPage";
