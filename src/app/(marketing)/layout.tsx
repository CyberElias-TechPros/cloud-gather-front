import { MarketingLayout } from "@/components/layout/MarketingLayout";

/** Public, indexable pages: sticky marketing header + footer. */
export default function MarketingGroupLayout({ children }: { children: React.ReactNode }) {
  return <MarketingLayout>{children}</MarketingLayout>;
}
