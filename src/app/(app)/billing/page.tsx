import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

export const metadata: Metadata = pageMetadata({ title: "Billing", path: "/billing", noIndex: true });

export { default } from "@/pages/BillingPage";
