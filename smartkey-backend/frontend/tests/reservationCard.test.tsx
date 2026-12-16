import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { ReservationCard } from "@/components/owner/ReservationCard";
import type { Reservation } from "@/components/owner/owner-shared";

const originalZone = process.env.TZ;
//a zone far from utc, so a mix-up between utc and local time shows in the numbers
beforeAll(() => { process.env.TZ = "Europe/Bucharest"; });
afterAll(() => { if (originalZone === undefined) delete process.env.TZ; else process.env.TZ = originalZone; });
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

function reservation(overrides: Partial<Reservation> = {}): Reservation {
  return {
    id: "res-1", cabinId: "cabin-1", cabinName: "Cabana Brad", guestName: "Ana Pop", guestEmail: "ana@example.test", guestCount: 2,
    checkIn: "2027-07-10T12:00:00Z", checkOut: "2027-07-12T08:00:00Z", status: "PENDING", paymentStatus: "UNPAID",
    ...overrides,
  } as Reservation;
}

function setup(row: Reservation) {
  const request = vi.fn().mockResolvedValue({});
  const onChanged = vi.fn().mockResolvedValue(undefined);
  const onError = vi.fn();
  render(<ReservationCard row={row} boxes={[]} messages={[]} stayRequests={[]} request={request as never} onChanged={onChanged} onError={onError} />);
  return { request, onChanged, onError };
}

describe("ReservationCard stay times", () => {
  it("shows the stay times in local time and saves the same instants", async () => {
    const { request } = setup(reservation());
    fireEvent.click(screen.getByRole("button", { name: "Editează rezervarea" }));
    //12:00 and 08:00 utc are 15:00 and 11:00 in Bucharest in july
    expect(screen.getByLabelText("Check-in")).toHaveValue("2027-07-10");
    expect(screen.getByLabelText("Ora – Check-in")).toHaveValue("15:00");
    expect(screen.getByLabelText("Check-out")).toHaveValue("2027-07-12");
    expect(screen.getByLabelText("Ora – Check-out")).toHaveValue("11:00");

    fireEvent.click(screen.getByRole("button", { name: "Salvează modificările" }));
    await waitFor(() => expect(request).toHaveBeenCalledWith("reservations/res-1", expect.objectContaining({ method: "PUT" })));
    const save = request.mock.calls.find(([path]) => path === "reservations/res-1");
    const body = JSON.parse(String(save?.[1].body));
    expect(body.checkIn).toBe("2027-07-10T12:00:00.000Z");
    expect(body.checkOut).toBe("2027-07-12T08:00:00.000Z");
  });

  it("offers only whole hours and saves the picked hour on the hour", async () => {
    const { request } = setup(reservation());
    fireEvent.click(screen.getByRole("button", { name: "Editează rezervarea" }));
    const hours = Array.from((screen.getByLabelText("Ora – Check-in") as HTMLSelectElement).options).map((option) => option.value);
    expect(hours).toHaveLength(24);
    expect(hours.every((hour) => hour.endsWith(":00"))).toBe(true);

    fireEvent.change(screen.getByLabelText("Ora – Check-in"), { target: { value: "17:00" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează modificările" }));
    await waitFor(() => expect(request).toHaveBeenCalledWith("reservations/res-1", expect.objectContaining({ method: "PUT" })));
    const body = JSON.parse(String(request.mock.calls.find(([path]) => path === "reservations/res-1")?.[1].body));
    expect(body.checkIn).toBe("2027-07-10T14:00:00.000Z");
  });

  it("keeps a saved time with minutes as it is until the owner picks another hour", async () => {
    //11:30 utc is 14:30 in Bucharest in july, a stay saved before the whole-hour rule
    const { request } = setup(reservation({ checkIn: "2027-07-10T11:30:00Z" }));
    fireEvent.click(screen.getByRole("button", { name: "Editează rezervarea" }));
    const select = screen.getByLabelText("Ora – Check-in") as HTMLSelectElement;
    expect(select).toHaveValue("14:30");
    expect(select.selectedOptions[0].text).toBe("14:30 (valoare existentă)");
    expect(select.options).toHaveLength(25);

    fireEvent.click(screen.getByRole("button", { name: "Salvează modificările" }));
    await waitFor(() => expect(request).toHaveBeenCalledWith("reservations/res-1", expect.objectContaining({ method: "PUT" })));
    const body = JSON.parse(String(request.mock.calls.find(([path]) => path === "reservations/res-1")?.[1].body));
    expect(body.checkIn).toBe("2027-07-10T11:30:00.000Z");
  });
});

describe("ReservationCard no-show", () => {
  it("is final: no edit, cancel, reject or access code actions", () => {
    setup(reservation({ status: "NO_SHOW" }));
    expect(screen.getByText("Neprezentare")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Editează rezervarea" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Anulează rezervarea" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Refuză" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Confirmă" })).toBeNull();
  });
});

describe("ReservationCard reject and cancel", () => {
  function open() {
    //the details content is in the dom while the card is closed
    return setup(reservation());
  }

  it("keeps the rejection and the cancellation reasons apart", () => {
    open();
    fireEvent.change(screen.getByLabelText("Motivul refuzului"), { target: { value: "Date indisponibile" } });
    expect(screen.getByLabelText("Motivul anulării")).toHaveValue("");
    expect(screen.getByRole("button", { name: "Anulează rezervarea" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Refuză" })).toBeEnabled();
  });

  it("asks for confirmation and does nothing when the owner declines", () => {
    vi.spyOn(window, "confirm").mockReturnValue(false);
    const { request } = open();
    fireEvent.change(screen.getByLabelText("Motivul refuzului"), { target: { value: "Date indisponibile" } });
    fireEvent.click(screen.getByRole("button", { name: "Refuză" }));
    expect(window.confirm).toHaveBeenCalledWith("Refuzi rezervarea lui Ana Pop? Acțiunea nu poate fi anulată.");
    //the child panels load their own data on mount, only the action itself must be missing
    expect(request.mock.calls.some(([path]) => String(path).endsWith("/reject"))).toBe(false);
  });

  it("rejects with its own reason after confirmation", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const { request, onChanged } = open();
    fireEvent.change(screen.getByLabelText("Motivul refuzului"), { target: { value: "Date indisponibile" } });
    fireEvent.click(screen.getByRole("button", { name: "Refuză" }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    expect(request).toHaveBeenCalledWith("reservations/res-1/reject", { method: "POST", body: JSON.stringify({ reason: "Date indisponibile" }) });
  });

  it("cancels with its own reason after confirmation", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const { request, onChanged } = open();
    fireEvent.change(screen.getByLabelText("Motivul anulării"), { target: { value: "Cerere oaspete" } });
    fireEvent.click(screen.getByRole("button", { name: "Anulează rezervarea" }));
    expect(window.confirm).toHaveBeenCalledWith("Anulezi rezervarea lui Ana Pop? Acțiunea nu poate fi anulată.");
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    expect(request).toHaveBeenCalledWith("reservations/res-1/cancel", { method: "POST", body: JSON.stringify({ reason: "Cerere oaspete" }) });
  });

  it("uses the destructive button style for both actions", () => {
    open();
    expect(screen.getByRole("button", { name: "Refuză" })).toHaveClass("button-danger");
    expect(screen.getByRole("button", { name: "Anulează rezervarea" })).toHaveClass("button-danger");
  });
});
