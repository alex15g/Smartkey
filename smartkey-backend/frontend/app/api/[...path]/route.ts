import { NextRequest, NextResponse } from "next/server";

const refreshCookie = "smartkey_refresh";
const refreshMaxAge = 60 * 60 * 24 * 30;

type Context = { params: Promise<{ path: string[] }> };

function backendUrl(path: string, search: string) {
  const base = process.env.SMARTKEY_API_URL ?? "http://localhost:8080";
  return `${base.replace(/\/$/, "")}/api/${path}${search}`;
}

function sameOrigin(request: NextRequest) {
  const origin = request.headers.get("origin");
  return !origin || new URL(origin).host === request.headers.get("host");
}

function cookieOptions() {
  return {
    httpOnly: true,
    secure: process.env.NODE_ENV === "production",
    sameSite: "lax" as const,
    path: "/api/auth",
    maxAge: refreshMaxAge,
  };
}

async function handle(request: NextRequest, context: Context) {
  const { path: parts } = await context.params;
  const path = parts.join("/");
  if (["POST", "PUT", "PATCH", "DELETE"].includes(request.method) && !sameOrigin(request)) {
    return NextResponse.json({ message: "Invalid request origin" }, { status: 403 });
  }

  if (path === "auth/login" && request.method === "POST") {
    return authRequest(request, path, { cookieAction: "set" });
  }
  if (path === "auth/refresh" && request.method === "POST") {
    const token = request.cookies.get(refreshCookie)?.value;
    if (!token) return NextResponse.json({ message: "Session expired" }, { status: 401 });
    return authRequest(request, path, { cookieAction: "rotate", refreshToken: token });
  }
  if (path === "auth/logout" && request.method === "POST") {
    return logout(request, path);
  }

  //x-forwarded-for is not forwarded: the client controls it when next is exposed directly
  const headers = new Headers();
  for (const name of ["accept", "content-type", "authorization", "idempotency-key"]) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }
  const init: RequestInit = { method: request.method, headers, cache: "no-store", redirect: "manual" };
  if (!(["GET", "HEAD"].includes(request.method))) init.body = await request.arrayBuffer();
  let upstream: Response;
  try {
    upstream = await fetch(backendUrl(path, request.nextUrl.search), init);
  } catch {
    return NextResponse.json({ message: "SmartKey API is unavailable" }, { status: 502 });
  }
  const responseHeaders = new Headers();
  for (const name of ["content-type", "cache-control", "content-disposition", "referrer-policy", "x-robots-tag", "retry-after"]) {
    const value = upstream.headers.get(name);
    if (value) responseHeaders.set(name, value);
  }
  responseHeaders.set("Cache-Control", "no-store");
  return new NextResponse(upstream.body, { status: upstream.status, headers: responseHeaders });
}

async function authRequest(request: NextRequest, path: string,
  options: { cookieAction: "set" | "rotate"; refreshToken?: string }) {
  let body: Record<string, unknown>;
  try {
    body = options.refreshToken ? { refreshToken: options.refreshToken } : await request.json();
  } catch {
    return NextResponse.json({ message: "Invalid request" }, { status: 400 });
  }
  let upstream: Response;
  try {
    upstream = await fetch(backendUrl(path, ""), {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
      cache: "no-store",
    });
  } catch {
    return NextResponse.json({ message: "SmartKey API is unavailable" }, { status: 502 });
  }
  const payload = await upstream.json().catch(() => ({})) as Record<string, unknown>;
  const refreshToken = upstream.ok && typeof payload.refreshToken === "string" ? payload.refreshToken : null;
  delete payload.refreshToken;
  const headers = new Headers({ "Cache-Control": "no-store" });
  const retryAfter = upstream.headers.get("retry-after");
  if (retryAfter) headers.set("Retry-After", retryAfter);
  const response = NextResponse.json(payload, { status: upstream.status, headers });
  if (refreshToken) {
    response.cookies.set(refreshCookie, refreshToken, cookieOptions());
  } else if (options.cookieAction === "rotate" && upstream.status === 401) {
    //only a token the backend rejected ends the session, 429 and 5xx keep the cookie
    clearRefreshCookie(response);
  }
  return response;
}

async function logout(request: NextRequest, path: string) {
  const token = request.cookies.get(refreshCookie)?.value;
  let response = new NextResponse(null, { status: 204, headers: { "Cache-Control": "no-store" } });
  if (token) {
    try {
      const upstream = await fetch(backendUrl(path, ""), {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ refreshToken: token }),
        cache: "no-store",
      });
      if (!upstream.ok) {
        const problem = await upstream.json().catch(() => ({ message: "Logout failed" })) as Record<string, unknown>;
        response = NextResponse.json(problem, { status: upstream.status, headers: { "Cache-Control": "no-store" } });
      }
    } catch {
      response = NextResponse.json({ message: "SmartKey API is unavailable" }, { status: 502, headers: { "Cache-Control": "no-store" } });
    }
  }
  //the browser cookie is removed even when the backend could not revoke the token
  clearRefreshCookie(response);
  return response;
}

function clearRefreshCookie(response: NextResponse) {
  response.cookies.set(refreshCookie, "", { ...cookieOptions(), maxAge: 0 });
}

export const GET = handle;
export const POST = handle;
export const PUT = handle;
export const PATCH = handle;
export const DELETE = handle;
