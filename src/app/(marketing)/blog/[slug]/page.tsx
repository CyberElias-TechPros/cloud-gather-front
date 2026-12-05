import type { Metadata } from "next";
import BlogPostPage from "@/pages/BlogPostPage";
import { pageMetadata } from "@/lib/metadata";
import { apiGet } from "@/lib/server-api";

interface PostPayload {
  post: { title: string; excerpt: string; slug: string; image: string | null; author: string; date?: string; published_at?: string };
}

export const dynamic = "force-dynamic";

/** Real, crawlable metadata: title, description, article OG tags, JSON-LD. */
export async function generateMetadata({ params }: { params: Promise<{ slug: string }> }): Promise<Metadata> {
  const { slug } = await params;
  const payload = await apiGet<PostPayload>(`/blog/${encodeURIComponent(slug)}`).catch(() => null);
  const post = payload?.post
    ? { ...payload.post, date: new Date(payload.post.date || payload.post.published_at || Date.now()) }
    : null;
  if (!post) return pageMetadata({ title: "Blog post", path: `/blog/${slug}`, noIndex: true });
  return pageMetadata({
    title: post.title,
    description: post.excerpt,
    path: `/blog/${post.slug}`,
    type: "article",
    image: post.image || undefined,
    authors: [post.author],
    publishedTime: post.date.toISOString(),
  });
}

export default BlogPostPage;
