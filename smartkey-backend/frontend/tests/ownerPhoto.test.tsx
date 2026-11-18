import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { OwnerPhoto } from "@/components/owner/OwnerPhoto";

const { refresh } = vi.hoisted(() => ({ refresh: vi.fn() }));
vi.mock("@/lib/auth", () => ({ useAuth: () => ({ accessToken: "owner-token", refresh }) }));

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("owner photo retrieval", () => {
  it("loads private image bytes with the owner authorization token", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(new Blob(["image"]), {
      status: 200, headers: { "Content-Type": "image/png" },
    })));
    vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:owner-image");
    vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => undefined);

    render(<OwnerPhoto src="/api/cabins/cabin-id/images/photo-id" alt="Cabana" />);

    expect(await screen.findByRole("img", { name: "Cabana" })).toHaveAttribute("src", "blob:owner-image");
    const [url, options] = vi.mocked(fetch).mock.calls[0]!;
    expect(url).toBe("/api/cabins/cabin-id/images/photo-id");
    expect(new Headers(options?.headers).get("Authorization")).toBe("Bearer owner-token");
    expect(options?.cache).toBe("no-store");
  });

  it("shows a retrieval error instead of silently rendering a broken image", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("not found", { status: 404 })));

    render(<OwnerPhoto src="/api/cabins/cabin-id/images/photo-id" alt="Cabana" />);

    expect(await screen.findByRole("img", { name: "Cabana: imaginea nu a putut fi încărcată" }))
      .toHaveTextContent("Imaginea nu a putut fi încărcată.");
  });
});
