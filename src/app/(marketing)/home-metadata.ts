import type { Metadata } from "next";
import { pageMetadata } from "@/lib/metadata";

/** Landing page metadata — the canonical root the whole site links back to. */
export const metadata: Metadata = pageMetadata({
  title: "CloudGather",
  path: "/",
  description:
    "Connect Google Drive, Dropbox, OneDrive, Box and more. Browse, search, organize and share all of your files from a single dashboard.",
});
