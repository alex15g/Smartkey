import type { MetadataRoute } from "next";

export type SitemapProperty = { slug: string; updatedAt: string };
export type SitemapCabin = { id: string };

//only public pages are listed, the private routes never appear here
export function buildSitemapEntries(base: string, properties: SitemapProperty[],
  cabinsBySlug: Record<string, SitemapCabin[]>): MetadataRoute.Sitemap {
  const entries: MetadataRoute.Sitemap = [{ url: base, changeFrequency: "monthly", priority: 0.5 }];
  for (const property of properties) {
    const slug = encodeURIComponent(property.slug);
    const lastModified = new Date(property.updatedAt);
    const known = Number.isNaN(lastModified.getTime()) ? undefined : lastModified;
    entries.push({ url: `${base}/p/${slug}`, lastModified: known, changeFrequency: "weekly", priority: 1 });
    entries.push({ url: `${base}/p/${slug}/contact`, lastModified: known, changeFrequency: "monthly", priority: 0.5 });
    for (const cabin of cabinsBySlug[property.slug] ?? []) {
      entries.push({ url: `${base}/p/${slug}/cabins/${encodeURIComponent(cabin.id)}`, lastModified: known, changeFrequency: "weekly", priority: 0.8 });
    }
  }
  return entries;
}
