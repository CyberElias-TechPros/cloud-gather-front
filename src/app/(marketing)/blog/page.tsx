import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Blog", path: "/blog" });

export const dynamic = "force-dynamic";

export { default } from "@/pages/BlogPage";
