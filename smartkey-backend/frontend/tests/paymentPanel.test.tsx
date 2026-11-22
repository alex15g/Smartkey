import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ownerDownload } from "@/lib/owner-api";
import { PaymentPanel, toLocalInput } from "@/components/owner/PaymentPanel";
import { paymentStatusLabel } from "@/lib/payment-status";
import type { OwnerCalendarReservation } from "@/lib/use-owner-calendar-data";

vi.mock("@/lib/owner-api", () => ({ ownerDownload: vi.fn(async () => new Blob(["%PDF-"])) }));

const SUMMARY = { netPaid: 200, refundedTotal: 0, cancellationPenaltyAmount: null, suggestedRefund: null };

function reservation(overrides: Partial<OwnerCalendarReservation> = {}): OwnerCalendarReservation {
  return {
    id: "res-1", cabinId: "cabin-1", cabinName: "Cabana Lac", guestName: "Ana Pop", guestEmail: "ana@example.test",
    guestCount: 2, checkIn: "2027-03-09T13:00:00Z", checkOut: "2027-03-11T09:00:00Z", status: "CONFIRMED",
    source: "MANUAL", totalPrice: 500, currency: "RON", paymentStatus: "NOT_RECORDED", ...overrides,
  };
}

function setup(res: OwnerCalendarReservation, handlers: Record<string, (init?: RequestInit) => unknown> = {}) {
  const request = vi.fn(async (path: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${path}`;
    if (key === "GET reservations/res-1/payments") return [];
    if (key === "GET reservations/res-1/refunds") return [];
    if (key === "GET reservations/res-1/payments/summary") return SUMMARY;
    if (handlers[key]) return handlers[key](init);
    throw new Error(`unexpected ${key}`);
  });
  const onChanged = vi.fn(async () => {});
  render(<PaymentPanel reservation={res} request={request as never} onChanged={onChanged} />);
  return { request, onChanged };
}

afterEach(() => cleanup());

describe("PaymentPanel", () => {
  it("shows romanian labels for every payment status", () => {
    expect(paymentStatusLabel("NOT_RECORDED")).toBe("Neplătit");
    expect(paymentStatusLabel("PARTIAL")).toBe("Plătit parțial");
    expect(paymentStatusLabel("DEPOSIT_PAID")).toBe("Avans plătit");
    expect(paymentStatusLabel("PAID")).toBe("Achitat");
  });

  it("shows the deposit paid badge and no overdue badge when nothing is overdue", async () => {
    setup(reservation({ paymentStatus: "DEPOSIT_PAID", depositAmount: 100, paymentOverdue: false }));
    expect(screen.getByText("Avans plătit")).toBeTruthy();
    expect(screen.queryByText("Plată restantă")).toBeNull();
    await waitFor(() => expect(screen.getByText("Nicio încasare înregistrată.")).toBeTruthy());
  });

  it("shows the overdue badge with the overdue part", () => {
    setup(reservation({ paymentOverdue: true, depositOverdue: true, balanceOverdue: false }));
    expect(screen.getByText("Neplătit")).toBeTruthy();
    expect(screen.getByText("Plată restantă")).toBeTruthy();
    expect(screen.getByText("Avans restant")).toBeTruthy();
    expect(screen.queryByText("Sold restant")).toBeNull();
  });

  it("fills the form from the saved terms", () => {
    const due = "2027-02-01T10:00:00Z";
    setup(reservation({ depositAmount: 150, depositDueAt: due, balanceDueAt: null }));
    expect((screen.getByLabelText("Avans") as HTMLInputElement).value).toBe("150");
    expect((screen.getByLabelText("Scadență avans") as HTMLInputElement).value).toBe(toLocalInput(due));
    expect((screen.getByLabelText("Scadență sold") as HTMLInputElement).value).toBe("");
  });

  it("saves the terms with the expected payload and refreshes the reservations", async () => {
    const put = vi.fn(() => ({}));
    const { onChanged } = setup(reservation(), { "PUT reservations/res-1/payments/terms": put });
    fireEvent.change(screen.getByLabelText("Avans"), { target: { value: "120.50" } });
    fireEvent.change(screen.getByLabelText("Scadență avans"), { target: { value: "2027-02-01T10:00" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează termenii" }));

    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    const body = JSON.parse((put.mock.calls[0] as unknown as [RequestInit])[0].body as string);
    expect(body.depositAmount).toBe(120.5);
    expect(body.depositDueAt).toBe(new Date("2027-02-01T10:00").toISOString());
    expect(body.balanceDueAt).toBeNull();
    expect(screen.getByText("Termenii de plată au fost salvați.")).toBeTruthy();
  });

  it("clears the deposit when the field is emptied and shows server errors", async () => {
    const put = vi.fn(() => { throw new Error("the deposit is greater than the total price"); });
    setup(reservation({ depositAmount: 100 }), { "PUT reservations/res-1/payments/terms": put });
    fireEvent.change(screen.getByLabelText("Avans"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează termenii" }));

    await waitFor(() => expect(screen.getByText("the deposit is greater than the total price")).toBeTruthy());
    const body = JSON.parse((put.mock.calls[0] as unknown as [RequestInit])[0].body as string);
    expect(body.depositAmount).toBeNull();
  });

  it("disables the deposit while the reservation has no price", () => {
    setup(reservation({ totalPrice: null }));
    expect((screen.getByLabelText("Avans") as HTMLInputElement).disabled).toBe(true);
    expect(screen.getByText("Avansul poate fi setat după calcularea prețului.")).toBeTruthy();
  });

  it("records a payment and reloads the list", async () => {
    let recorded = false;
    const post = vi.fn(() => { recorded = true; return {}; });
    const request = vi.fn(async (path: string, init?: RequestInit) => {
      if (init?.method === "POST") return post();
      if (path.endsWith("/summary")) return SUMMARY;
      if (path.endsWith("/refunds")) return [];
      return recorded ? [{ amount: 50, method: "CASH", receivedAt: "2027-03-01T10:00:00Z" }] : [];
    });
    const onChanged = vi.fn(async () => {});
    render(<PaymentPanel reservation={reservation()} request={request as never} onChanged={onChanged} />);
    fireEvent.change(screen.getByLabelText("Sumă"), { target: { value: "50" } });
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează plata" }));

    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    //the amount keeps two decimals and the method is shown in words
    await waitFor(() => expect(screen.getByText(/50,00\sRON Numerar/)).toBeTruthy());
  });

  it("records a refund with the expected payload and reloads the money summary", async () => {
    let refunded = false;
    const post = vi.fn((init: RequestInit) => { refunded = init.method === "POST"; return {}; });
    const request = vi.fn(async (path: string, init?: RequestInit) => {
      if (init?.method === "POST" && path.endsWith("/refunds")) return post(init);
      if (path.endsWith("/summary")) return refunded ? { ...SUMMARY, netPaid: 150, refundedTotal: 50 } : SUMMARY;
      if (path.endsWith("/refunds")) return refunded ? [{ amount: 50, method: "BANK_TRANSFER", refundedAt: "2027-03-05T10:00:00Z" }] : [];
      return [];
    });
    const onChanged = vi.fn(async () => {});
    render(<PaymentPanel reservation={reservation({ status: "CANCELLED" })} request={request as never} onChanged={onChanged} />);
    await waitFor(() => expect(screen.getByText(/Încasat net: 200/)).toBeTruthy());
    fireEvent.change(screen.getByLabelText("Sumă rambursare"), { target: { value: "50" } });
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează rambursarea" }));

    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    const body = JSON.parse((post.mock.calls[0] as unknown as [RequestInit])[0].body as string);
    expect(body.amount).toBe(50);
    expect(body.method).toBe("BANK_TRANSFER");
    await waitFor(() => expect(screen.getByText(/Încasat net: 150/)).toBeTruthy());
    expect(screen.getByText(/Rambursări: 50,00\sRON Transfer bancar/)).toBeTruthy();
  });

  it("shows the server error when the refund is refused", async () => {
    const post = vi.fn(() => { throw new Error("the refund is greater than the amount paid"); });
    setup(reservation(), { "POST reservations/res-1/refunds": post });
    fireEvent.change(screen.getByLabelText("Sumă rambursare"), { target: { value: "900" } });
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează rambursarea" }));
    await waitFor(() => expect(screen.getByText("the refund is greater than the amount paid")).toBeTruthy());
  });

  it("offers the penalty only for a cancelled reservation and saves it", async () => {
    const { unmount } = render(<PaymentPanel reservation={reservation()} request={(async () => []) as never} onChanged={async () => {}} />);
    expect(screen.queryByLabelText("Penalizare anulare")).toBeNull();
    unmount();

    const put = vi.fn(() => ({}));
    setup(reservation({ status: "CANCELLED" }), { "PUT reservations/res-1/cancellation-penalty": put });
    fireEvent.change(screen.getByLabelText("Penalizare anulare"), { target: { value: "120.5" } });
    fireEvent.change(screen.getByLabelText("Notă penalizare"), { target: { value: "anulare târzie" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează penalizarea" }));

    await waitFor(() => expect(screen.getByText("Penalizarea a fost salvată.")).toBeTruthy());
    const body = JSON.parse((put.mock.calls[0] as unknown as [RequestInit])[0].body as string);
    expect(body).toEqual({ amount: 120.5, note: "anulare târzie" });
  });

  it("downloads the informational pro-forma", async () => {
    URL.createObjectURL = vi.fn(() => "blob:test");
    URL.revokeObjectURL = vi.fn();
    setup(reservation());
    fireEvent.click(screen.getByRole("button", { name: /Descarcă proforma/ }));
    await waitFor(() => expect(ownerDownload).toHaveBeenCalledWith("reservations/res-1/pro-forma.pdf", null));
    await waitFor(() => expect(URL.revokeObjectURL).toHaveBeenCalled());
  });
});
