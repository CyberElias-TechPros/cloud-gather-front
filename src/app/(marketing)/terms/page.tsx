import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Terms of service", path: "/terms" });

export { default } from "@/pages/TermsPage";
