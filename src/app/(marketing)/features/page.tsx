import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Features", path: "/features" });

export { default } from "@/pages/FeaturesPage";
