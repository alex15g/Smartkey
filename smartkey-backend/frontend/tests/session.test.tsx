import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider, useAuth } from "@/lib/auth";
import { ownerFetch } from "@/lib/owner-api";
import { getAccessToken, setAccessToken } from "@/lib/session";

function Probe() {
  const auth = useAuth();
  return <div>
    <output>{auth.ready ? auth.accessToken ?? "no-session" : "loading-session"}</output>
    <button onClick={() => { void ownerFetch("owner/dashboard", auth.accessToken).catch(() => undefined); }}>Load owner data</button>
    <button onClick={() => { void auth.signOut(); }}>Sign out</button>
  </div>;
}

beforeEach(() => {
  setAccessToken(null);
  vi.stubGlobal("fetch", vi.fn());
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe("shared browser session", () => {
  it("updates AuthProvider after ownerFetch refreshes and retries once", async () => {
    const fetchMock = vi.mocked(fetch);
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ accessToken: "fresh-access" }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ dashboard: true }), { status: 200 }));
    render(<AuthProvider><Probe /></AuthProvider>);
    await waitFor(() => expect(screen.getByText("no-session")).toBeInTheDocument());
    fireEvent.click(screen.getByRole("button", { name: "Load owner data" }));
    await waitFor(() => expect(screen.getByText("fresh-access")).toBeInTheDocument());
    expect(getAccessToken()).toBe("fresh-access");
    expect(fetchMock.mock.calls.filter(([url]) => url === "/api/owner/dashboard")).toHaveLength(2);
    const retryHeaders = fetchMock.mock.calls.at(-1)?.[1]?.headers as Headers;
    expect(retryHeaders.get("Authorization")).toBe("Bearer fresh-access");
  });

  it("does not retry a protected request repeatedly after a second 401", async () => {
    const fetchMock = vi.mocked(fetch);
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ accessToken: "fresh-access" }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ detail: "still unauthorized" }), { status: 401 }));
    render(<AuthProvider><Probe /></AuthProvider>);
    await waitFor(() => expect(screen.getByText("no-session")).toBeInTheDocument());
    fireEvent.click(screen.getByRole("button", { name: "Load owner data" }));
    await waitFor(() => expect(fetchMock.mock.calls.filter(([url]) => url === "/api/owner/dashboard")).toHaveLength(2));
    expect(fetchMock.mock.calls.filter(([url]) => url === "/api/auth/refresh")).toHaveLength(2);
  });

  it("clears the shared session after logout", async () => {
    const fetchMock = vi.mocked(fetch);
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    render(<AuthProvider><Probe /></AuthProvider>);
    await waitFor(() => expect(screen.getByText("no-session")).toBeInTheDocument());
    setAccessToken("active-access");
    await waitFor(() => expect(screen.getByText("active-access")).toBeInTheDocument());
    fireEvent.click(screen.getByRole("button", { name: "Sign out" }));
    await waitFor(() => expect(screen.getByText("no-session")).toBeInTheDocument());
    expect(fetchMock).toHaveBeenCalledWith("/api/auth/logout", { method: "POST" });
  });
});
