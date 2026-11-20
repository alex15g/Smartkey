import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { webcrypto } from "node:crypto";
import { ReservationForm } from "@/components/public/ReservationForm";
import { ExtrasPanel } from "@/components/owner/ExtrasPanel";
import { CouponsPanel } from "@/components/owner/CouponsPanel";
import type { PublicCabin, PublicExtra, PublicProperty } from "@/lib/api/types";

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
const extras: PublicExtra[] = [
  { id: "extra-sauna", name: "Saună", description: "O seară", price: 50, mode: "PER_STAY", currency: "EUR" },
  { id: "extra-wood", name: "Lemne", description: null, price: 10, mode: "PER_NIGHT", currency: "EUR" },
];
const quote = { currency: "EUR", nights: 2, nightly: [], accommodation: 200, longStayDiscount: 0,
  couponDiscount: 20, couponCode: "VARA10", extraGuests: 0, cleaningFee: 10, total: 260,
  extras: [{ id: "extra-sauna", name: "Saună", mode: "PER_STAY", unitPrice: 50, units: 1, lineTotal: 50 },
    { id: "extra-wood", name: "Lemne", mode: "PER_NIGHT", unitPrice: 10, units: 2, lineTotal: 20 }], extrasTotal: 70 };

beforeEach(() => {
  vi.clearAllMocks(); sessionStorage.clear();
  vi.stubGlobal("crypto", { randomUUID: () => "reservation-key-1", subtle: webcrypto.subtle });
});
afterEach(() => { cleanup(); sessionStorage.clear(); vi.unstubAllGlobals(); });

function renderForm(list: PublicExtra[] = extras) {
  render(<ReservationForm property={property} cabin={cabin} extras={list} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
}

describe("fn-16b public booking form", () => {
  it("shows no extras block when the cabin has no extras", () => {
    renderForm([]);

    expect(screen.queryByText("Extra opționale")).toBeNull();
    expect(screen.getByLabelText("Cod de reducere (opțional)")).toBeInTheDocument();
  });

  it("lists the extras with their price and how they are charged", () => {
    renderForm();

    expect(screen.getByLabelText(/Saună/)).toBeInTheDocument();
    expect(screen.getByText(/pe sejur/)).toBeInTheDocument();
    expect(screen.getByText(/pe noapte/)).toBeInTheDocument();
  });

  it("asks for the quote with the chosen extras and the coupon and shows every line", async () => {
    mocks.getQuote.mockResolvedValue(quote);
    renderForm();
    fireEvent.click(screen.getByLabelText(/Saună/));
    fireEvent.click(screen.getByLabelText(/Lemne/));
    fireEvent.change(screen.getByLabelText("Cod de reducere (opțional)"), { target: { value: " vara10 " } });
    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));

    await screen.findByText(/Estimare pentru 2 nopți/);
    expect(mocks.getQuote.mock.calls[0][4]).toEqual({ extraIds: ["extra-sauna", "extra-wood"], coupon: "vara10" });
    expect(screen.getByText("Cupon VARA10")).toBeInTheDocument();
    expect(screen.getByText("Lemne × 2")).toBeInTheDocument();
    expect(screen.getByText("Saună")).toBeInTheDocument();
  });

  it("drops a quote when the extras or the coupon change", async () => {
    mocks.getQuote.mockResolvedValue(quote);
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));
    await screen.findByText(/Estimare pentru 2 nopți/);

    fireEvent.click(screen.getByLabelText(/Saună/));

    expect(screen.queryByText(/Estimare pentru 2 nopți/)).toBeNull();
  });

  it("shows one message for a coupon the server refuses", async () => {
    mocks.getQuote.mockRejectedValue(new Error("the coupon is not valid"));
    renderForm();
    fireEvent.change(screen.getByLabelText("Cod de reducere (opțional)"), { target: { value: "NOPE" } });
    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Codul de reducere nu este valid.");
  });

  it("sends the extras and the coupon with the booking", async () => {
    mocks.createReservation.mockResolvedValue({ status: "PENDING", guestReservationUrl: null });
    renderForm();
    fireEvent.click(screen.getByLabelText(/Lemne/));
    fireEvent.change(screen.getByLabelText("Cod de reducere (opțional)"), { target: { value: "VARA10" } });
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));

    await waitFor(() => expect(mocks.createReservation).toHaveBeenCalled());
    expect(mocks.createReservation.mock.calls[0][0]).toMatchObject({ extraIds: ["extra-wood"], couponCode: "VARA10" });
  });

  it("sends no coupon code when the field is empty", async () => {
    mocks.createReservation.mockResolvedValue({ status: "PENDING", guestReservationUrl: null });
    renderForm([]);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));

    await waitFor(() => expect(mocks.createReservation).toHaveBeenCalled());
    expect(mocks.createReservation.mock.calls[0][0]).toMatchObject({ extraIds: [], couponCode: null });
  });
});

describe("fn-16b owner panels", () => {
  const cabins = [{ id: "cabin-1", name: "Cabana Stejar" }];

  it("lists the extras and creates one for a cabin", async () => {
    const request = vi.fn()
      .mockResolvedValueOnce([{ id: "e1", cabinId: null, name: "Saună", description: null, price: 50, mode: "PER_STAY", active: true }])
      .mockResolvedValue([]);
    render(<ExtrasPanel cabins={cabins} request={request as never} />);

    expect(await screen.findByText("Saună")).toBeInTheDocument();
    fireEvent.change(screen.getAllByLabelText("Nume")[0], { target: { value: "Lemne" } });
    fireEvent.change(screen.getAllByLabelText("Preț")[0], { target: { value: "10" } });
    fireEvent.change(screen.getAllByLabelText("Se plătește")[0], { target: { value: "PER_NIGHT" } });
    fireEvent.change(screen.getAllByLabelText("Cabană")[0], { target: { value: "cabin-1" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează extra-ul" }));

    await waitFor(() => expect(request).toHaveBeenCalledWith("extras", expect.objectContaining({ method: "POST" })));
    const body = JSON.parse((request.mock.calls.find((call) => call[1]?.method === "POST")?.[1] as RequestInit).body as string);
    expect(body).toMatchObject({ name: "Lemne", price: 10, mode: "PER_NIGHT", cabinId: "cabin-1", active: true });
  });

  it("shows the uses of a coupon and creates one without a limit", async () => {
    const request = vi.fn()
      .mockResolvedValueOnce([{ id: "c1", cabinId: null, code: "VARA10", type: "PERCENT", value: 10, validFrom: null, validTo: null, maxUses: 5, usedCount: 2, active: true }])
      .mockResolvedValue([]);
    render(<CouponsPanel cabins={cabins} request={request as never} />);

    expect(await screen.findByText(/folosit 2 din 5 ori/)).toBeInTheDocument();
    fireEvent.change(screen.getAllByLabelText("Cod")[0], { target: { value: "IARNA" } });
    fireEvent.change(screen.getAllByLabelText("Tip")[0], { target: { value: "FIXED" } });
    fireEvent.change(screen.getAllByLabelText("Valoare")[0], { target: { value: "25" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează cuponul" }));

    await waitFor(() => expect(request).toHaveBeenCalledWith("coupons", expect.objectContaining({ method: "POST" })));
    const body = JSON.parse((request.mock.calls.find((call) => call[1]?.method === "POST")?.[1] as RequestInit).body as string);
    expect(body).toMatchObject({ code: "IARNA", type: "FIXED", value: 25, maxUses: null, validFrom: null, validTo: null, cabinId: null, active: true });
  });

  it("shows the error of a refused coupon", async () => {
    const request = vi.fn().mockResolvedValueOnce([]).mockRejectedValueOnce(new Error("this coupon code already exists"));
    render(<CouponsPanel cabins={cabins} request={request as never} />);
    await screen.findByText("Nu există cupoane.");
    fireEvent.change(screen.getAllByLabelText("Cod")[0], { target: { value: "DUPLICAT" } });
    fireEvent.change(screen.getAllByLabelText("Valoare")[0], { target: { value: "5" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează cuponul" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("this coupon code already exists");
  });
});
