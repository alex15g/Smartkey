const FALLBACK = "http://localhost:3000";

//public base url used for canonical links, the sitemap and robots.txt, set SITE_URL in production
export function siteUrl(): string {
  const configured = process.env.SITE_URL?.trim();
  if (!configured) return FALLBACK;
  try {
    const url = new URL(configured);
    if (url.protocol !== "http:" && url.protocol !== "https:") return FALLBACK;
    return url.origin + url.pathname.replace(/\/$/, "");
  } catch {
    return FALLBACK;
  }
}

//paths that must never be indexed, also used by robots.txt
export const PRIVATE_PATHS = ["/owner", "/staff", "/reservations", "/cleaning", "/api", "/auth", "/login", "/team"] as const;
