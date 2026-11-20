/** @vitest-environment node */
import { describe, expect, it } from "vitest";
import { GET } from "@/app/healthz/route";
import nextConfig from "@/next.config";

async function headersFor(source: string) {
  const rules = await nextConfig.headers!();
  return Object.fromEntries(rules.filter((rule) => rule.source === source).flatMap((rule) => rule.headers).map((h) => [h.key, h.value]));
}

describe("security headers", () => {
  it("sets the browser protections on every page", async () => {
    const headers = await headersFor("/:path*");

    expect(headers["X-Content-Type-Options"]).toBe("nosniff");
    expect(headers["X-Frame-Options"]).toBe("DENY");
    expect(headers["Referrer-Policy"]).toBe("strict-origin-when-cross-origin");
    expect(headers["Permissions-Policy"]).toContain("camera=()");
    expect(headers["Cross-Origin-Opener-Policy"]).toBe("same-origin");
  });

  it("starts the content security policy in report-only mode", async () => {
    const headers = await headersFor("/:path*");

    expect(headers).not.toHaveProperty("Content-Security-Policy");
    const policy = headers["Content-Security-Policy-Report-Only"];
    expect(policy).toContain("default-src 'self'");
    expect(policy).toContain("frame-ancestors 'none'");
    expect(policy).toContain("object-src 'none'");
  });

  it("leaves hsts to the reverse proxy", async () => {
    expect(await headersFor("/:path*")).not.toHaveProperty("Strict-Transport-Security");
  });

  it("keeps the stricter guest page rules after the global ones", async () => {
    const rules = await nextConfig.headers!();
    const global = rules.findIndex((rule) => rule.source === "/:path*");
    const guest = rules.findIndex((rule) => rule.source === "/reservations/:token*");
    expect(global).toBeGreaterThanOrEqual(0);
    expect(guest).toBeGreaterThan(global);
    expect(await headersFor("/reservations/:token*")).toMatchObject({ "Referrer-Policy": "no-referrer", "Cache-Control": "no-store, private" });
  });

  it("does not announce the framework", () => {
    expect(nextConfig.poweredByHeader).toBe(false);
  });
});

describe("health probe", () => {
  it("answers 200 without the backend and is never cached", async () => {
    const response = GET();

    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("no-store");
    expect(await response.text()).toBe("ok");
  });
});
