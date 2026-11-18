import { afterEach, describe, expect, it, vi } from "vitest";
import { clearReservationIdempotencyKey, getReservationIdempotencyKey } from "@/lib/reservationIdempotency";

afterEach(() => {
  sessionStorage.clear();
  vi.restoreAllMocks();
});

describe("reservation idempotency keys", () => {
  it("reuses a key for the same manual reservation payload and clears it after success", async () => {
    vi.spyOn(crypto.subtle, "digest").mockImplementation(async (_algorithm, data) => {
      const bytes = new Uint8Array(data as ArrayBuffer);
      const hash = bytes.reduce((value, byte) => (value * 31 + byte) >>> 0, 7);
      return new Uint8Array(32).fill(hash % 256).buffer;
    });
    vi.spyOn(crypto, "randomUUID").mockReturnValue("reservation-request-key");
    const payload = { cabinId: "cabin-1", guestName: "Guest", checkIn: "2027-06-01T12:00:00Z" };

    const first = await getReservationIdempotencyKey("cabin-1", payload);
    const retry = await getReservationIdempotencyKey("cabin-1", payload);

    expect(first).toBe("reservation-request-key");
    expect(retry).toBe(first);
    clearReservationIdempotencyKey("cabin-1", first);
    expect(sessionStorage.getItem("smartkey:reservation:cabin-1")).toBeNull();
  });

  it("creates a new key when a retry changes the payload", async () => {
    vi.spyOn(crypto.subtle, "digest").mockImplementation(async (_algorithm, data) => {
      const bytes = new Uint8Array(data as ArrayBuffer);
      const hash = bytes.reduce((value, byte) => (value * 31 + byte) >>> 0, 7);
      return new Uint8Array(32).fill(hash % 256).buffer;
    });
    vi.spyOn(crypto, "randomUUID").mockReturnValueOnce("request-key-1").mockReturnValueOnce("request-key-2");

    const first = await getReservationIdempotencyKey("cabin-1", { guestName: "Guest" });
    const changed = await getReservationIdempotencyKey("cabin-1", { guestName: "Updated Guest" });

    expect(first).toBe("request-key-1");
    expect(changed).toBe("request-key-2");
  });
});
