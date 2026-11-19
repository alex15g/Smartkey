import { afterEach, describe, expect, it } from "vitest";
import robots from "@/app/robots";
import { metaDescription, noIndexMetadata } from "@/lib/seo";
import { PRIVATE_PATHS, siteUrl } from "@/lib/site";
import { buildSitemapEntries } from "@/lib/sitemap";

const original = process.env.SITE_URL;
afterEach(() => {
  if (original === undefined) delete process.env.SITE_URL;
  else process.env.SITE_URL = original;
});

describe("site url", () => {
  it("falls back to localhost when it is missing or invalid", () => {
    delete process.env.SITE_URL;
    expect(siteUrl()).toBe("http://localhost:3000");
    process.env.SITE_URL = "not a url";
    expect(siteUrl()).toBe("http://localhost:3000");
    process.env.SITE_URL = "javascript:alert(1)";
    expect(siteUrl()).toBe("http://localhost:3000");
  });

  it("uses the configured address without a trailing slash", () => {
    process.env.SITE_URL = "https://stays.example/";
    expect(siteUrl()).toBe("https://stays.example");
    process.env.SITE_URL = "https://stays.example/app/";
    expect(siteUrl()).toBe("https://stays.example/app");
  });
});

describe("robots.txt", () => {
  it("blocks the private routes, allows the rest and points to the sitemap", () => {
    process.env.SITE_URL = "https://stays.example";
    const result = robots();
    const rule = Array.isArray(result.rules) ? result.rules[0] : result.rules;
    expect(rule.allow).toBe("/");
    for (const path of ["/owner", "/staff", "/reservations", "/cleaning", "/api", "/auth", "/login", "/team"]) {
      expect(rule.disallow).toContain(path);
    }
    expect(rule.disallow).toEqual([...PRIVATE_PATHS]);
    expect(result.sitemap).toBe("https://stays.example/sitemap.xml");
  });
});

describe("sitemap", () => {
  const base = "https://stays.example";

  it("lists only the home page without properties", () => {
    expect(buildSitemapEntries(base, [], {}).map((entry) => entry.url)).toEqual([base]);
  });

  it("lists the property, its contact page and its cabins", () => {
    const entries = buildSitemapEntries(base, [{ slug: "codru", updatedAt: "2026-11-19T10:00:00Z" }, { slug: "stejar", updatedAt: "bad date" }],
      { codru: [{ id: "c1" }, { id: "c2" }] });
    expect(entries.map((entry) => entry.url)).toEqual([
      base, `${base}/p/codru`, `${base}/p/codru/contact`, `${base}/p/codru/cabins/c1`, `${base}/p/codru/cabins/c2`,
      `${base}/p/stejar`, `${base}/p/stejar/contact`,
    ]);
    expect(entries[1].lastModified).toEqual(new Date("2026-11-19T10:00:00Z"));
    expect(entries[5].lastModified).toBeUndefined();
  });

  it("never contains a private route", () => {
    const urls = buildSitemapEntries(base, [{ slug: "codru", updatedAt: "2026-11-19T10:00:00Z" }], { codru: [{ id: "c1" }] })
      .map((entry) => new URL(entry.url).pathname);
    for (const url of urls) {
      expect(PRIVATE_PATHS.some((path) => url === path || url.startsWith(`${path}/`))).toBe(false);
    }
  });

  it("encodes unusual slugs", () => {
    const [, property] = buildSitemapEntries(base, [{ slug: "a b", updatedAt: "2026-11-19T10:00:00Z" }], {});
    expect(property.url).toBe(`${base}/p/a%20b`);
  });
});

describe("meta description", () => {
  it("flattens whitespace and keeps short texts", () => {
    expect(metaDescription("  Cabana\n\n  la   munte ")).toBe("Cabana la munte");
    expect(metaDescription(null)).toBe("");
  });

  it("cuts long texts at a word boundary", () => {
    const result = metaDescription("cuvânt ".repeat(60), 100);
    expect(result.length).toBeLessThanOrEqual(100);
    expect(result.endsWith("…")).toBe(true);
    expect(result).not.toMatch(/cuvân…$/);
  });

  it("marks private pages as noindex", () => {
    expect(noIndexMetadata.robots).toEqual({ index: false, follow: false });
  });
});
