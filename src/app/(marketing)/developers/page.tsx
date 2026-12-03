import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Developers", path: "/developers" });

export { default } from "@/pages/DevelopersPage";
