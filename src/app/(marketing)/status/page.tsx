import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "System status", path: "/status" });

export { default } from "@/pages/StatusPage";
