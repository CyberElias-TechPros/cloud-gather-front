import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Storage", path: "/storage", noIndex: true });

export { default } from "@/pages/StoragePage";
