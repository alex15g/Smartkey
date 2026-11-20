/** @vitest-environment node */
import { NextRequest } from "next/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { POST } from "@/app/api/[...path]/route";
import nextConfig from "@/next.config";

const origin = "http://localhost:3000";

function call(path: string, init: { headers?: Record<string, string>; body?: string; cookie?: string } = {}) {
  const headers: Record<string, string> = { host: "localhost:3000", "content-type": "application/json", ...init.headers };
  if (init.cookie) headers.cookie = `smartkey_refresh=${init.cookie}`;
  const request = new NextRequest(`${origin}/api/${path}`, { method: "POST", headers, body: init.body ?? "{}" });
  return POST(request, { params: Promise.resolve({ path: path.split("/") }) });
}

function json(status: number, body: unknown, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
}

function sentBody(index = 0) {
  return JSON.parse(String(vi.mocked(fetch).mock.calls[index][1]?.body)) as Record<string, unknown>;
}

beforeEach(() => {
  vi.stubGlobal("fetch", vi.fn());
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

describe("next config", () => {
  it("has no /api rewrite that would bypass the route handler", async () => {
    const rewrites = nextConfig.rewrites ? await nextConfig.rewrites() : [];
    const rules = Array.isArray(rewrites) ? rewrites
      : [...rewrites.beforeFiles ?? [], ...rewrites.afterFiles ?? [], ...rewrites.fallback ?? []];
    expect(rules.filter((rule) => rule.source.startsWith("/api"))).toEqual([]);
  });
});

describe("bff login", () => {
  it("moves the refresh token from the body into an HttpOnly cookie", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(200, { accessToken: "access-1", refreshToken: "refresh-1", tokenType: "Bearer" }));
    const response = await call("auth/login", { body: JSON.stringify({ email: "owner@example.test", password: "test-only" }) });

    expect(response.status).toBe(200);
    const body = await response.json() as Record<string, unknown>;
    expect(body.accessToken).toBe("access-1");
    expect(body).not.toHaveProperty("refreshToken");
    const cookie = response.cookies.get("smartkey_refresh");
    expect(cookie?.value).toBe("refresh-1");
    expect(cookie).toMatchObject({ httpOnly: true, sameSite: "lax", path: "/api/auth", secure: false });
    expect(response.headers.get("cache-control")).toBe("no-store");
  });

  it("marks the cookie Secure in production", async () => {
    vi.stubEnv("NODE_ENV", "production");
    vi.mocked(fetch).mockResolvedValueOnce(json(200, { accessToken: "access-1", refreshToken: "refresh-1" }));
    const response = await call("auth/login", { body: JSON.stringify({ email: "owner@example.test", password: "test-only" }) });

    expect(response.cookies.get("smartkey_refresh")).toMatchObject({ httpOnly: true, sameSite: "lax", secure: true });
    expect(response.headers.get("set-cookie")).toMatch(/HttpOnly/i);
    expect(response.headers.get("set-cookie")).toMatch(/Secure/i);
  });

  it("forwards Retry-After when login is rate limited and sets no cookie", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(429, { detail: "Too many requests" }, { "Retry-After": "42" }));
    const response = await call("auth/login", { body: JSON.stringify({ email: "owner@example.test", password: "test-only" }) });

    expect(response.status).toBe(429);
    expect(response.headers.get("retry-after")).toBe("42");
    expect(response.cookies.get("smartkey_refresh")).toBeUndefined();
  });
});

describe("bff refresh", () => {
  it("returns 401 without calling the backend when the cookie is missing", async () => {
    const response = await call("auth/refresh");
    expect(response.status).toBe(401);
    expect(fetch).not.toHaveBeenCalled();
  });

  it("sends the cookie token to the backend and rotates the cookie", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(200, { accessToken: "access-2", refreshToken: "refresh-2" }));
    const response = await call("auth/refresh", { cookie: "refresh-1" });

    expect(sentBody()).toEqual({ refreshToken: "refresh-1" });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ accessToken: "access-2" });
    expect(response.cookies.get("smartkey_refresh")).toMatchObject({ value: "refresh-2", httpOnly: true });
  });

  it("clears the cookie when the backend rejects the token", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(401, { detail: "Refresh token is invalid or expired" }));
    const response = await call("auth/refresh", { cookie: "revoked" });

    expect(response.status).toBe(401);
    expect(response.cookies.get("smartkey_refresh")).toMatchObject({ value: "", maxAge: 0, path: "/api/auth" });
  });

  it("keeps the cookie and forwards Retry-After on 429", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(429, { detail: "Too many requests" }, { "Retry-After": "30" }));
    const response = await call("auth/refresh", { cookie: "refresh-1" });

    expect(response.status).toBe(429);
    expect(response.headers.get("retry-after")).toBe("30");
    expect(response.headers.get("set-cookie")).toBeNull();
  });

  it("keeps the cookie on a backend 5xx", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(503, { detail: "Service unavailable" }));
    const response = await call("auth/refresh", { cookie: "refresh-1" });

    expect(response.status).toBe(503);
    expect(response.headers.get("set-cookie")).toBeNull();
  });

  it("keeps the cookie when the backend is unreachable", async () => {
    vi.mocked(fetch).mockRejectedValueOnce(new TypeError("fetch failed"));
    const response = await call("auth/refresh", { cookie: "refresh-1" });

    expect(response.status).toBe(502);
    expect(response.headers.get("set-cookie")).toBeNull();
  });
});

describe("bff logout", () => {
  it("revokes the cookie token and clears the cookie", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(new Response(null, { status: 204 }));
    const response = await call("auth/logout", { cookie: "refresh-1" });

    expect(sentBody()).toEqual({ refreshToken: "refresh-1" });
    expect(response.status).toBe(204);
    expect(response.cookies.get("smartkey_refresh")).toMatchObject({ value: "", maxAge: 0 });
  });

  it("clears the cookie but reports the backend error", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(500, { detail: "Internal error" }));
    const response = await call("auth/logout", { cookie: "refresh-1" });

    expect(response.status).toBe(500);
    expect(await response.json()).toEqual({ detail: "Internal error" });
    expect(response.cookies.get("smartkey_refresh")).toMatchObject({ value: "", maxAge: 0 });
  });

  it("clears the cookie and returns 502 when the backend is unreachable", async () => {
    vi.mocked(fetch).mockRejectedValueOnce(new TypeError("fetch failed"));
    const response = await call("auth/logout", { cookie: "refresh-1" });

    expect(response.status).toBe(502);
    expect(response.cookies.get("smartkey_refresh")).toMatchObject({ value: "", maxAge: 0 });
  });
});

describe("bff proxy", () => {
  it("rejects a cross-origin state-changing request without calling the backend", async () => {
    const response = await call("auth/login", { headers: { origin: "https://attacker.example" } });
    expect(response.status).toBe(403);
    expect(fetch).not.toHaveBeenCalled();
  });

  it("forwards Retry-After from a rate-limited api response", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(429, { detail: "Too many requests" }, { "Retry-After": "15" }));
    const response = await call("reservations", { headers: { "idempotency-key": "key-1" } });

    expect(response.status).toBe(429);
    expect(response.headers.get("retry-after")).toBe("15");
  });

  it("does not forward a client-supplied X-Forwarded-For header", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(201, { id: "reservation-1" }));
    await call("reservations", { headers: { "x-forwarded-for": "203.0.113.7" } });

    const headers = vi.mocked(fetch).mock.calls[0][1]?.headers as Headers;
    expect(headers.get("x-forwarded-for")).toBeNull();
  });
});

describe("bff behind a trusted reverse proxy", () => {
  function sentHeaders(index = 0) {
    return vi.mocked(fetch).mock.calls[index][1]?.headers as Headers;
  }

  it("forwards the address set by the proxy on api calls when the option is on", async () => {
    vi.stubEnv("SMARTKEY_TRUST_PROXY_HEADERS", "true");
    vi.mocked(fetch).mockResolvedValueOnce(json(201, { id: "reservation-1" }));
    await call("reservations", { headers: { "x-forwarded-for": "203.0.113.7" } });

    expect(sentHeaders().get("x-forwarded-for")).toBe("203.0.113.7");
  });

  it("forwards the address on login, refresh and logout too", async () => {
    vi.stubEnv("SMARTKEY_TRUST_PROXY_HEADERS", "true");
    vi.mocked(fetch)
      .mockResolvedValueOnce(json(200, { accessToken: "a" }))
      .mockResolvedValueOnce(json(200, { accessToken: "b" }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    const forwarded = { "x-forwarded-for": "198.51.100.4, 10.0.0.2" };
    await call("auth/login", { headers: forwarded, body: JSON.stringify({ email: "owner@example.test", password: "test-only" }) });
    await call("auth/refresh", { headers: forwarded, cookie: "refresh-1" });
    await call("auth/logout", { headers: forwarded, cookie: "refresh-1" });

    for (const index of [0, 1, 2]) expect(sentHeaders(index).get("x-forwarded-for")).toBe("198.51.100.4, 10.0.0.2");
  });

  it("ignores the header when the option is off, even on login", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(200, { accessToken: "a" }));
    await call("auth/login", { headers: { "x-forwarded-for": "203.0.113.7" }, body: "{}" });

    expect(sentHeaders().get("x-forwarded-for")).toBeNull();
  });

  it("does not forward a value that is not an address list", async () => {
    vi.stubEnv("SMARTKEY_TRUST_PROXY_HEADERS", "true");
    vi.mocked(fetch).mockResolvedValueOnce(json(200, {}));
    await call("reservations", { headers: { "x-forwarded-for": "evil<script>, 1.2.3.4" } });

    expect(sentHeaders().get("x-forwarded-for")).toBeNull();
  });

  it("compares the origin with x-forwarded-host only when the option is on", async () => {
    const headers = { origin: "https://smartkey.example.test", host: "frontend:3000", "x-forwarded-host": "smartkey.example.test" };

    const rejected = await call("auth/login", { headers });
    expect(rejected.status).toBe(403);

    vi.stubEnv("SMARTKEY_TRUST_PROXY_HEADERS", "true");
    vi.mocked(fetch).mockResolvedValueOnce(json(200, { accessToken: "a" }));
    const accepted = await call("auth/login", { headers, body: "{}" });
    expect(accepted.status).toBe(200);
  });

  it("still rejects a foreign origin behind the proxy", async () => {
    vi.stubEnv("SMARTKEY_TRUST_PROXY_HEADERS", "true");
    const response = await call("auth/login", {
      headers: { origin: "https://attacker.example", host: "frontend:3000", "x-forwarded-host": "smartkey.example.test" },
    });

    expect(response.status).toBe(403);
    expect(fetch).not.toHaveBeenCalled();
  });
});
