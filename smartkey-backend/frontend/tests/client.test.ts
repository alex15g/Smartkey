import { afterEach, describe, expect, it, vi } from "vitest";
import { getQuote, createReservation } from "@/lib/api/client";

afterEach(() => vi.unstubAllGlobals());

describe("API client", () => {
  it("uses the same-origin proxy and returns quote data", async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ total: 120, currency: "EUR" }), { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);
    await expect(getQuote("cabin/one", "2027-06-01T12:00:00Z", "2027-06-03T09:00:00Z", 2))
      .resolves.toMatchObject({ total: 120, currency: "EUR" });
    expect(fetchMock.mock.calls[0][0]).toContain("/api/public/cabins/cabin%2Fone/quote?");
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ cache: "no-store" });
  });

  it("surfaces safe API error messages", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(JSON.stringify({ detail: "dates unavailable" }), { status: 409 })));
    await expect(getQuote("cabin", "a", "b", 2)).rejects.toMatchObject({ status: 409, message: "dates unavailable" });
  });

  it("submits reservation JSON with an idempotency key", async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ status: "PENDING" }), { status: 201 }));
    vi.stubGlobal("fetch", fetchMock);
    await createReservation({ termsAccepted: true }, "request-key");
    expect(fetchMock.mock.calls[0][0]).toBe("/api/reservations");
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: "POST", headers: {
      "Idempotency-Key": "request-key", "Content-Type": "application/json",
    } });
  });
});
