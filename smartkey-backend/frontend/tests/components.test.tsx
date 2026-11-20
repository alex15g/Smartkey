import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { webcrypto } from "node:crypto";
import { SearchForm } from "@/components/public/SearchForm";
import { CabinGallery } from "@/components/public/CabinGallery";
import { GuestReservationActions } from "@/components/public/GuestReservationActions";
import { ReservationForm } from "@/components/public/ReservationForm";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";

const mocks = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn(), createReservation: vi.fn(), getQuote: vi.fn(), cancel: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: mocks.push, refresh: mocks.refresh }) }));
vi.mock("@/lib/api/client", () => ({
  createReservation: mocks.createReservation,
  getQuote: mocks.getQuote,
  cancelGuestReservation: mocks.cancel,
}));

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

let nextKey = 0;

function stubBrowserCrypto() {
  nextKey = 0;
  vi.stubGlobal("crypto", { randomUUID: () => `reservation-key-${++nextKey}`, subtle: webcrypto.subtle });
}

beforeEach(() => { vi.clearAllMocks(); sessionStorage.clear(); stubBrowserCrypto(); });
afterEach(() => { cleanup(); sessionStorage.clear(); vi.unstubAllGlobals(); });

describe("public guest components", () => {
  it("validates search dates before navigation", () => {
    render(<SearchForm slug={property.slug} />);
    fireEvent.click(screen.getByRole("button", { name: "Caută disponibilitate" }));
    expect(screen.getByRole("alert")).toHaveTextContent("date valide");
    expect(mocks.push).not.toHaveBeenCalled();
  });

  it("shows an inline message when the check-out is not after the check-in and does not navigate", () => {
    render(<SearchForm slug={property.slug} />);
    fireEvent.change(screen.getByLabelText("Sosire"), { target: { value: "2027-06-10" } });
    const checkOut = screen.getByLabelText("Plecare");
    expect(checkOut).toHaveAttribute("min", "2027-06-11");
    fireEvent.change(checkOut, { target: { value: "2027-06-10" } });
    expect(screen.getByRole("alert")).toHaveTextContent("Data de plecare trebuie să fie după data de sosire.");
    expect(checkOut).toHaveAttribute("aria-invalid", "true");
    fireEvent.click(screen.getByRole("button", { name: "Caută disponibilitate" }));
    expect(mocks.push).not.toHaveBeenCalled();
    fireEvent.change(checkOut, { target: { value: "2027-06-12" } });
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("flags a reversed range in the booking form and offers the arrival time as whole hours", () => {
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-05" initialCheckOut="2027-06-03" />);
    expect(screen.getByRole("alert")).toHaveTextContent("Data de plecare trebuie să fie după data de sosire.");
    expect(screen.getByLabelText("Plecare")).toHaveAttribute("min", "2027-06-06");
    expect(screen.getByRole("button", { name: "Calculează prețul" })).toBeDisabled();
    const arrival = screen.getByLabelText("Ora estimată de sosire");
    expect(arrival.tagName).toBe("SELECT");
    expect(within(arrival).getAllByRole("option")).toHaveLength(25);
    fireEvent.change(screen.getByLabelText("Plecare"), { target: { value: "2027-06-07" } });
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("shows the empty gallery state", () => {
    render(<CabinGallery name="Cabana Stejar" photos={[]} />);
    expect(screen.getByText("Fotografiile nu sunt disponibile.")).toBeInTheDocument();
  });

  it("renders a quote and submits explicit policy acceptance", async () => {
    mocks.getQuote.mockResolvedValue({ currency: "EUR", nights: 2, nightly: [], accommodation: 100,
      longStayDiscount: 0, extraGuests: 0, cleaningFee: 10, total: 110 });
    mocks.createReservation.mockResolvedValue({ status: "PENDING", guestReservationUrl: "http://localhost:3000/reservations/opaque-token" });
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));
    await screen.findByText(/Estimare pentru 2 nopți/);
    expect(screen.getByText(/110/)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    await waitFor(() => expect(mocks.createReservation).toHaveBeenCalled());
    expect(mocks.createReservation.mock.calls[0][0]).toMatchObject({
      propertySlug: property.slug, cabinId: cabin.id, termsVersion: "terms-2",
      cancellationPolicyVersion: "cancel-3", paymentMethod: "CASH", termsAccepted: true,
      cancellationPolicyAccepted: true, privacyAccepted: true,
    });
    expect(await screen.findByRole("status")).toHaveTextContent("În așteptarea confirmării");
    expect(screen.getByRole("link", { name: "Vezi cererea de rezervare" })).toHaveAttribute("href", "http://localhost:3000/reservations/opaque-token");
    expect(mocks.createReservation.mock.calls[0][1]).toBe("reservation-key-1");
    expect(sessionStorage.length).toBe(0);
  });

  it("does not submit without the privacy notice acceptance", async () => {
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    expect(screen.getByRole("link", { name: "notificarea de confidențialitate" })).toHaveAttribute("href", "/confidentialitate");
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    expect(mocks.createReservation).not.toHaveBeenCalled();
  });

  it("shows no guest link when the response has none or an unsafe one", async () => {
    mocks.createReservation.mockResolvedValue({ status: "PENDING", guestReservationUrl: "javascript:alert(1)" });
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    await screen.findByRole("status");
    expect(screen.queryByRole("link", { name: "Vezi cererea de rezervare" })).toBeNull();
  });

  it("reuses the key after a network failure and stores no guest details", async () => {
    mocks.createReservation.mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValueOnce({ status: "PENDING" });
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));

    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    await screen.findByRole("alert");
    const saved = sessionStorage.getItem("smartkey:reservation:cabin-id");
    expect(saved).not.toContain("Guest Example");
    expect(saved).not.toContain("guest@example.com");

    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    await screen.findByRole("status");
    expect(mocks.createReservation.mock.calls.map((call) => call[1]))
      .toEqual(["reservation-key-1", "reservation-key-1"]);
    expect(sessionStorage.length).toBe(0);
  });

  it("creates a different key when normalized reservation data changes", async () => {
    mocks.createReservation.mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValueOnce({ status: "PENDING" });
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest Example" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));

    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    await screen.findByRole("alert");
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "other@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));
    await screen.findByRole("status");

    expect(mocks.createReservation.mock.calls.map((call) => call[1]))
      .toEqual(["reservation-key-1", "reservation-key-2"]);
  });

  it("posts guest cancellation only when permitted and reports errors", async () => {
    mocks.cancel.mockRejectedValue(new Error("too late"));
    vi.stubGlobal("confirm", () => true);
    render(<GuestReservationActions token="opaque-link-token" allowed />);
    fireEvent.click(screen.getByRole("button", { name: "Anulează rezervarea" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("too late");
    expect(mocks.cancel).toHaveBeenCalledWith("opaque-link-token");
    cleanup();
    render(<GuestReservationActions token="opaque-link-token" allowed={false} />);
    expect(screen.queryByRole("button", { name: "Anulează rezervarea" })).not.toBeInTheDocument();
  });
});
