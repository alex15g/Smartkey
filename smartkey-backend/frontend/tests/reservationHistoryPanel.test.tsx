import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReservationHistoryPanel, actionLabel } from "@/components/owner/ReservationHistoryPanel";

afterEach(() => cleanup());

describe("ReservationHistoryPanel", () => {
  it("loads nothing until the owner asks for the history", () => {
    const request = vi.fn();
    render(<ReservationHistoryPanel reservationId="res-1" request={request as never} />);
    expect(request).not.toHaveBeenCalled();
  });

  it("shows entries with romanian labels, the old and new price and a fallback for unknown actions", async () => {
    const rows = [
      { id: "1", action: "RESERVATION_PRICE_CHANGED", createdAt: "2027-03-02T10:00:00Z", detail: "price=500.00 RON -> 420.00 RON; paymentStatus=NOT_RECORDED; source=MANUAL" },
      { id: "2", action: "SOMETHING_NEW", createdAt: "2027-03-01T10:00:00Z", detail: null },
    ];
    const request = vi.fn(async () => rows);
    render(<ReservationHistoryPanel reservationId="res-1" request={request as never} />);
    fireEvent.click(screen.getByRole("button", { name: "Încarcă istoricul rezervării" }));

    await waitFor(() => expect(screen.getByText("Preț modificat")).toBeTruthy());
    expect(request).toHaveBeenCalledWith("reservations/res-1/history?limit=100");
    expect(screen.getByText(/500\.00 RON -> 420\.00 RON/)).toBeTruthy();
    expect(screen.getByText("SOMETHING_NEW")).toBeTruthy();
    expect(actionLabel("PAYMENT_RECORDED")).toBe("Plată înregistrată");
  });

  it("shows an empty state and server errors", async () => {
    const request = vi.fn().mockResolvedValueOnce([]).mockRejectedValueOnce(new Error("reservation not found"));
    render(<ReservationHistoryPanel reservationId="res-1" request={request as never} />);
    fireEvent.click(screen.getByRole("button", { name: "Încarcă istoricul rezervării" }));
    await waitFor(() => expect(screen.getByText("Nu există modificări înregistrate pentru această rezervare.")).toBeTruthy());

    fireEvent.click(screen.getByRole("button", { name: "Încarcă istoricul rezervării" }));
    await waitFor(() => expect(screen.getByText("reservation not found")).toBeTruthy());
  });
});
