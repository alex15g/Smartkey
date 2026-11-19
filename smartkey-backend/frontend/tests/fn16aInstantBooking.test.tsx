import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { webcrypto } from "node:crypto";
import { ReservationForm } from "@/components/public/ReservationForm";
import { CabinForm, type OwnerCabin } from "@/components/owner/CabinForms";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";

const mocks = vi.hoisted(() => ({ createReservation: vi.fn(), getQuote: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));
vi.mock("@/lib/api/client", () => ({ createReservation: mocks.createReservation, getQuote: mocks.getQuote }));

const property: PublicProperty = {
  slug: "pensiunea-codru", name: "Pensiunea Codru", description: "", location: "Brașov",
  publicEmail: null, publicPhone: null, checkInTime: "15:00:00", checkOutTime: "11:00:00",
  timezone: "Europe/Bucharest", currency: "EUR", termsVersion: "terms-2", termsText: "Termeni de test",
  cancellationPolicyVersion: "cancel-3", cancellationPolicy: "Anulare până la termen.",
  guestCancellationEnabled: true, cancellationDeadlineHours: 24,
  paymentMethods: [{ method: "CASH", instructions: "Numerar la sosire" }], featuredCabins: [], faq: [],
};
const cabin: PublicCabin = {
  id: "cabin-id", propertySlug: property.slug, propertyName: property.name, location: property.location,
  name: "Cabana Stejar", description: "Lângă pădure", capacity: 4, facilities: ["Saună"],
  houseRules: "Fără fumat", timezone: property.timezone, currency: property.currency,
  checkInTime: property.checkInTime, checkOutTime: property.checkOutTime, photos: [],
};

beforeEach(() => {
  vi.clearAllMocks(); sessionStorage.clear();
  vi.stubGlobal("crypto", { randomUUID: () => "reservation-key-1", subtle: webcrypto.subtle });
});
afterEach(() => { cleanup(); sessionStorage.clear(); vi.unstubAllGlobals(); });

function fillAndSubmit(button: string) {
  fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
  fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
  fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
  fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
  fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
  fireEvent.click(screen.getByRole("button", { name: button }));
}

describe("fn-16a public booking form", () => {
  it("keeps the request wording when the cabin is not instant", () => {
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);

    expect(screen.queryByText("Confirmare imediată")).toBeNull();
    expect(screen.getByRole("button", { name: "Trimite cererea de rezervare" })).toBeInTheDocument();
    expect(screen.getByText(/confirmată numai după aprobarea proprietarului/)).toBeInTheDocument();
  });

  it("shows the instant wording and the confirmed message for an instant cabin", async () => {
    mocks.createReservation.mockResolvedValue({ status: "CONFIRMED", guestReservationUrl: "http://localhost:3000/reservations/opaque-token" });
    render(<ReservationForm property={property} cabin={{ ...cabin, instantBooking: true }} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);

    expect(screen.getByText("Confirmare imediată")).toBeInTheDocument();
    expect(screen.queryByText(/confirmată numai după aprobarea proprietarului/)).toBeNull();
    fillAndSubmit("Rezervă acum");

    expect(await screen.findByRole("status")).toHaveTextContent("Rezervarea a fost confirmată");
    expect(screen.getByRole("status")).not.toHaveTextContent("PENDING");
  });

  it("shows the last-minute and gap discount lines only when they apply", async () => {
    mocks.getQuote.mockResolvedValueOnce({ currency: "EUR", nights: 2, nightly: [], accommodation: 200,
      longStayDiscount: 0, lastMinuteDiscount: 30, gapDiscount: 0, extraGuests: 0, cleaningFee: 10, total: 180 });
    const { unmount } = render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));
    await screen.findByText(/Estimare pentru 2 nopți/);
    expect(screen.getByText("Reducere de ultim moment")).toBeInTheDocument();
    expect(screen.queryByText("Reducere pentru perioadă liberă scurtă")).toBeNull();
    unmount();

    mocks.getQuote.mockResolvedValueOnce({ currency: "EUR", nights: 2, nightly: [], accommodation: 200,
      longStayDiscount: 0, lastMinuteDiscount: 0, gapDiscount: 40, extraGuests: 0, cleaningFee: 10, total: 170 });
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));
    await screen.findByText(/Estimare pentru 2 nopți/);
    expect(screen.getByText("Reducere pentru perioadă liberă scurtă")).toBeInTheDocument();
    expect(screen.queryByText("Reducere de ultim moment")).toBeNull();
  });
});

describe("fn-16a owner cabin form", () => {
  const owned: OwnerCabin = { id: "c1", name: "Cabana", description: "", capacity: 4, active: true,
    houseRules: "", facilities: [], featured: false, instantBooking: false };

  it("offers the instant booking toggle only for an existing cabin and sends its value", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<CabinForm cabin={owned} onSave={onSave} />);

    fireEvent.click(screen.getByLabelText(/Rezervare instant/));
    fireEvent.click(screen.getByRole("button", { name: "Salvează cabana" }));

    await waitFor(() => expect(onSave).toHaveBeenCalled());
    expect(onSave.mock.calls[0][0]).toMatchObject({ instantBooking: true });
  });

  it("does not show the toggle when creating a cabin", () => {
    render(<CabinForm onSave={vi.fn()} />);

    expect(screen.queryByLabelText(/Rezervare instant/)).toBeNull();
  });
});
