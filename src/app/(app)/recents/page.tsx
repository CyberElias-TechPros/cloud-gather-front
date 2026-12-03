import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Recents", path: "/recents", noIndex: true });

export { default } from "@/pages/RecentsPage";
