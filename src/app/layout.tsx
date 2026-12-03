import type { Metadata, Viewport } from "next";
import "@/index.css";
import { Providers } from "@/components/providers";
import { siteConfig } from "@/lib/site";

export const metadata: Metadata = {
  metadataBase: new URL(siteConfig.url),
  title: {
    default: `${siteConfig.name} — ${siteConfig.tagline}`,
    template: `%s · ${siteConfig.name}`,
  },
  description: siteConfig.description,
  applicationName: siteConfig.name,
  authors: [{ name: siteConfig.name }],
  openGraph: {
    type: "website",
    siteName: siteConfig.name,
    title: `${siteConfig.name} — ${siteConfig.tagline}`,
    description: siteConfig.description,
    images: [siteConfig.ogImage],
    url: "/",
  },
  twitter: { card: "summary_large_image", site: siteConfig.twitter, images: [siteConfig.ogImage] },
  icons: {
    icon: [{ url: "/icon.svg", type: "image/svg+xml" }, { url: "/favicon-32x32.png", sizes: "32x32", type: "image/png" }],
    apple: [{ url: "/apple-touch-icon.png", sizes: "180x180" }],
  },
  manifest: "/site.webmanifest",
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: [
    { media: "(prefers-color-scheme: light)", color: "#4f46e5" },
    { media: "(prefers-color-scheme: dark)", color: "#0b1020" },
  ],
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en" suppressHydrationWarning>
      <body>
        <Providers>{children}</Providers>
        <noscript>
          <div style={{ maxWidth: "40rem", margin: "4rem auto", padding: "0 1.5rem", fontFamily: "system-ui, sans-serif", textAlign: "center" }}>
            <h1>{siteConfig.name} needs JavaScript</h1>
            <p>
              {siteConfig.name} manages your cloud storage accounts, which requires JavaScript to run securely in your browser.
              Please enable JavaScript and reload this page.
            </p>
          </div>
        </noscript>
      </body>
    </html>
  );
}
