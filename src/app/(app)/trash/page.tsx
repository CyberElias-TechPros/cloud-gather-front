import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Trash", path: "/trash", noIndex: true });

export { default } from "@/pages/TrashPage";
