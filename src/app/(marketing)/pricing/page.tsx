import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Pricing", path: "/pricing" });

export const dynamic = "force-dynamic";

export { default } from "@/pages/PricingPage";
