import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "About", path: "/about" });

export { default } from "@/pages/AboutPage";
