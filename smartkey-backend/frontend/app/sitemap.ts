import type { MetadataRoute } from "next";
import { serverGet } from "@/lib/api/client";
import { siteUrl } from "@/lib/site";
import { buildSitemapEntries, type SitemapCabin, type SitemapProperty } from "@/lib/sitemap";

//the list changes with the owners' content, so it is built on every request and not at build time
export const dynamic = "force-dynamic";

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const base = siteUrl();
  let properties: SitemapProperty[] = [];
  try {
    properties = await serverGet<SitemapProperty[]>("/public/properties");
  } catch {
    //without the api only the home page is listed
    return buildSitemapEntries(base, [], {});
  }
  const cabinsBySlug: Record<string, SitemapCabin[]> = {};
  await Promise.all(properties.map(async (property) => {
    try {
      cabinsBySlug[property.slug] = await serverGet<SitemapCabin[]>(`/public/properties/${encodeURIComponent(property.slug)}/cabins`);
    } catch {
      cabinsBySlug[property.slug] = [];
    }
  }));
  return buildSitemapEntries(base, properties, cabinsBySlug);
}
