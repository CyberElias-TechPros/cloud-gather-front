import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Files", path: "/files", noIndex: true });

export { default } from "@/pages/FilesPage";
