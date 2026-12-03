/**
 * Shared Next.js metadata helpers — the server-rendered equivalent of the old
 * client-side <Seo> component. Every route exports `metadata` built here so
 * titles, canonical URLs, Open Graph tags and robots directives are present in
 * the initial HTML (no JavaScript required to be indexable).
 */
import React from "react";
import type { Metadata } from "next";
import { siteConfig } from "./site";

interface PageMetaOptions {
  title: string;
  description?: string;
  /** Path portion of the canonical URL, e.g. "/pricing". */
  path?: string;
  noIndex?: boolean;
  type?: "website" | "article";
  image?: string;
  publishedTime?: string;
  authors?: string[];
}

export function pageMetadata({ title, description = siteConfig.description, path, noIndex = false, type = "website", image, publishedTime, authors }: PageMetaOptions): Metadata {
  const fullTitle = title === siteConfig.name ? title : `${title} · ${siteConfig.name}`;
  const url = `${siteConfig.url}${path ?? ""}`;
  const imageUrl = image?.startsWith("http") ? image : `${siteConfig.url}${image ?? siteConfig.ogImage}`;

  return {
    // Absolute titles: the root layout's `%s · CloudGather` template only
    // applies to plain strings, and these already carry the brand suffix.
    title: { absolute: fullTitle },
    description,
    alternates: { canonical: url },
    robots: noIndex
      ? { index: false, follow: false }
      : { index: true, follow: true, googleBot: { index: true, follow: true, "max-image-preview": "large" } },
    openGraph: {
      title: fullTitle,
      description,
      url,
      siteName: siteConfig.name,
      type,
      images: [{ url: imageUrl }],
      ...(publishedTime ? { publishedTime } : {}),
      ...(authors ? { authors } : {}),
    },
    twitter: {
      card: "summary_large_image",
      site: siteConfig.twitter,
      title: fullTitle,
      description,
      images: [imageUrl],
    },
  };
}

/** JSON-LD helper — renders into the page with `<JsonLd payload={…} />`. */
export const JsonLd: React.FC<{ payload: Record<string, unknown> | Record<string, unknown>[] }> = ({ payload }) => (
  <script
    type="application/ld+json"
    // Payloads are built server-side from trusted constants.
    dangerouslySetInnerHTML={{ __html: JSON.stringify(payload) }}
  />
);
