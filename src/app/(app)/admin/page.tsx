import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Admin console", path: "/admin", noIndex: true });

export { default } from "@/pages/AdminPage";
