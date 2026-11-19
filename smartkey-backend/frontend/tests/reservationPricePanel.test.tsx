import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReservationPricePanel, priceErrorMessage } from "@/components/owner/ReservationPricePanel";
import type { OwnerCalendarReservation } from "@/lib/use-owner-calendar-data";

function reservation(overrides: Partial<OwnerCalendarReservation> = {}): OwnerCalendarReservation {
  return {
    id: "res-1", cabinId: "cabin-1", guestName: "Ana Pop", guestEmail: "ana@example.test", guestCount: 2,
    checkIn: "2027-03-09T13:00:00Z", checkOut: "2027-03-11T09:00:00Z", status: "CONFIRMED", source: "MANUAL",
    totalPrice: 500, currency: "RON", paymentStatus: "NOT_RECORDED", ...overrides,
  };
}

function setup(res: OwnerCalendarReservation, put: (init?: RequestInit) => unknown = () => ({})) {
  const request = vi.fn(async (_path: string, init?: RequestInit) => put(init));
  const onChanged = vi.fn(async () => {});
  render(<ReservationPricePanel reservation={res} request={request as never} onChanged={onChanged} />);
  return { request, onChanged };
}

afterEach(() => cleanup());

describe("ReservationPricePanel", () => {
  it("fills the current price and marks a manual price", () => {
    setup(reservation({ priceManuallySet: true }));
    expect((screen.getByLabelText("Preț total") as HTMLInputElement).value).toBe("500");
    expect(screen.getByText(/preț setat manual/)).toBeTruthy();
    expect(screen.queryByLabelText("Monedă")).toBeNull();
  });

  it("saves the new price without a currency and refreshes the reservations", async () => {
    const { request, onChanged } = setup(reservation());
    fireEvent.change(screen.getByLabelText("Preț total"), { target: { value: "420.50" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează prețul" }));

    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    const [path, init] = request.mock.calls[0] as unknown as [string, RequestInit];
    expect(path).toBe("reservations/res-1/payments/price");
    expect(init.method).toBe("PUT");
    expect(JSON.parse(init.body as string)).toEqual({ totalPrice: 420.5 });
    expect(screen.getByText("Prețul a fost salvat.")).toBeTruthy();
  });

  it("asks for a currency only when the reservation has no price yet", async () => {
    const { request } = setup(reservation({ totalPrice: null, currency: null }));
    fireEvent.change(screen.getByLabelText("Preț total"), { target: { value: "300" } });
    fireEvent.change(screen.getByLabelText("Monedă"), { target: { value: "eur" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează prețul" }));

    await waitFor(() => expect(request).toHaveBeenCalled());
    const init = (request.mock.calls[0] as unknown as [string, RequestInit])[1];
    expect(JSON.parse(init.body as string)).toEqual({ totalPrice: 300, currency: "EUR" });
  });

  it("shows romanian messages for the price rules and does not refresh on errors", async () => {
    const { onChanged } = setup(reservation(), () => { throw new Error("the new price is below the amount already paid"); });
    fireEvent.click(screen.getByRole("button", { name: "Salvează prețul" }));

    await waitFor(() => expect(screen.getByText("Prețul nu poate fi mai mic decât suma deja încasată.")).toBeTruthy());
    expect(onChanged).not.toHaveBeenCalled();
    expect(priceErrorMessage("the deposit is greater than the new price")).toContain("avansul");
    expect(priceErrorMessage("something else")).toBe("something else");
  });
});
