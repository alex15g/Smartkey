"use client";

import { getAccessToken, refreshAccessToken } from "./session";

export class OwnerApiError extends Error {
  constructor(message: string, readonly status: number, readonly problem: Record<string, unknown>) {
    super(message);
    this.name = "OwnerApiError";
  }
}

export async function ownerFetch<T>(path: string, token: string | null, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  const activeToken = token ?? getAccessToken();
  if (activeToken) headers.set("Authorization", `Bearer ${activeToken}`);
  if (init.body && !(init.body instanceof FormData)) headers.set("Content-Type", "application/json");
  let response = await fetch(`/api/${path.replace(/^\//, "")}`, { ...init, headers, cache: "no-store" });
  if (response.status === 401) {
    const refreshedToken = await refreshAccessToken();
    if (refreshedToken) {
      headers.set("Authorization", `Bearer ${refreshedToken}`);
      response = await fetch(`/api/${path.replace(/^\//, "")}`, { ...init, headers, cache: "no-store" });
    }
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => ({})) as Record<string, unknown>;
    const detail = typeof problem.message === "string" ? problem.message
      : typeof problem.detail === "string" ? problem.detail : `Request failed (${response.status})`;
    throw new OwnerApiError(detail, response.status, problem);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}
