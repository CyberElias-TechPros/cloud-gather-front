import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Shared", path: "/shared", noIndex: true });

export { default } from "@/pages/SharedPage";
