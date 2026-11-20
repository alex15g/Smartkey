import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { webcrypto } from "node:crypto";
import { CabinBooking } from "@/components/public/CabinBooking";
import { CabinCard } from "@/components/public/CabinCard";
import { CabinGallery } from "@/components/public/CabinGallery";
import { ReservationForm } from "@/components/public/ReservationForm";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import { money, nightsBetween } from "@/lib/booking";

const mocks = vi.hoisted(() => ({ createReservation: vi.fn(), getQuote: vi.fn(), availability: vi.fn() }));
vi.mock("next/link", () => ({ default: ({ href, children, ...props }: React.AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) => <a href={href} {...props}>{children}</a> }));
vi.mock("next/image", () => ({ default: ({ alt }: { alt: string }) => <span role="img" aria-label={alt} /> }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));
vi.mock("@/lib/api/client", () => ({
  createReservation: mocks.createReservation, getQuote: mocks.getQuote, apiAvailability: mocks.availability,
}));

const property = {
  slug: "pensiunea-codru", name: "Pensiunea Codru", description: "", location: "Brașov",
  publicEmail: null, publicPhone: null, checkInTime: "15:00:00", checkOutTime: "11:00:00",
  timezone: "Europe/Bucharest", currency: "EUR", termsVersion: "t1", termsText: "Termeni",
  cancellationPolicyVersion: "c1", cancellationPolicy: "Anulare", guestCancellationEnabled: true,
  cancellationDeadlineHours: 24, paymentMethods: [{ method: "CASH", instructions: "Numerar" }], featuredCabins: [], faq: [],
} as unknown as PublicProperty;
const cabin = {
  id: "cabin-id", propertySlug: "pensiunea-codru", propertyName: "Pensiunea Codru", location: "Brașov",
  name: "Cabana Stejar", description: "Lângă pădure", capacity: 4, facilities: ["Wi-Fi", "Saună", "Parcare", "Grătar"],
  houseRules: "", timezone: "Europe/Bucharest", currency: "EUR", checkInTime: "15:00:00", checkOutTime: "11:00:00",
  photos: [],
} as unknown as PublicCabin;

const photos = [
  { id: "p1", url: "/1.jpg", order: 1 }, { id: "p2", url: "/2.jpg", order: 2 },
  { id: "p3", url: "/3.jpg", order: 3 }, { id: "p4", url: "/4.jpg", order: 4 },
];

beforeEach(() => {
  vi.clearAllMocks(); sessionStorage.clear();
  vi.stubGlobal("crypto", { randomUUID: () => "reservation-key-1", subtle: webcrypto.subtle });
  mocks.availability.mockResolvedValue({ cabinId: "c", timezone: "Europe/Bucharest", from: "", to: "", unavailablePeriods: [] });
});
afterEach(() => { cleanup(); sessionStorage.clear(); vi.unstubAllGlobals(); });

describe("stay helpers", () => {
  it("counts whole nights and refuses a range that is not usable", () => {
    expect(nightsBetween("2027-06-01", "2027-06-03")).toBe(2);
    expect(nightsBetween("2027-06-01", "2027-06-01")).toBe(0);
    expect(nightsBetween("2027-06-05", "2027-06-01")).toBe(0);
    expect(nightsBetween("", "2027-06-03")).toBe(0);
    //a daylight saving change must not drop or add a night
    expect(nightsBetween("2027-03-27", "2027-03-29")).toBe(2);
  });

  it("formats money in the chosen language", () => {
    expect(money(200, "EUR", "en")).toContain("200");
    expect(money(200, "EUR", "ro")).toContain("200");
  });
});

describe("cabin card", () => {
  it("shows at most three facilities and keeps the rest off the card", () => {
    render(<CabinCard cabin={cabin} />);
    for (const facility of ["Wi-Fi", "Saună", "Parcare"]) expect(screen.getByText(facility)).toBeInTheDocument();
    expect(screen.queryByText("Grătar")).toBeNull();
  });

  it("uses the heading level the page asks for", () => {
    const { rerender } = render(<CabinCard cabin={cabin} />);
    expect(screen.getByRole("heading", { level: 2, name: "Cabana Stejar" })).toBeInTheDocument();
    rerender(<CabinCard cabin={cabin} headingLevel={3} />);
    expect(screen.getByRole("heading", { level: 3, name: "Cabana Stejar" })).toBeInTheDocument();
  });
});

describe("cabin gallery", () => {
  it("counts the photos and moves the big image to the chosen one", () => {
    render(<CabinGallery name="Cabana" photos={photos} />);
    expect(screen.getByText("1 din 4")).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "Cabana, fotografie 1" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Fotografia 3" }));
    expect(screen.getByText("3 din 4")).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "Cabana, fotografie 3" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Fotografia 3" })).toHaveAttribute("aria-pressed", "true");
  });

  it("keeps every photo reachable in one strip and hides the counter for a single photo", () => {
    const { rerender } = render(<CabinGallery name="Cabana" photos={photos} />);
    const strip = screen.getByRole("group", { name: "Galerie foto" });
    expect(within(strip).getAllByRole("button")).toHaveLength(4);
    rerender(<CabinGallery name="Cabana" photos={[photos[0]]} />);
    expect(screen.queryByRole("group", { name: "Galerie foto" })).toBeNull();
    expect(screen.queryByText(/din 1/)).toBeNull();
  });
});

describe("booking summary", () => {
  it("asks for dates first, then names the stay and its price", async () => {
    mocks.getQuote.mockResolvedValue({ currency: "EUR", nights: 2, nightly: [], accommodation: 180,
      longStayDiscount: 0, extraGuests: 0, cleaningFee: 20, total: 200 });
    render(<CabinBooking property={property} cabin={cabin} initialCheckIn="" initialCheckOut="" initialGuests={2} />);
    const summary = screen.getByRole("region", { name: "Rezumatul sejurului" });
    expect(summary).toHaveTextContent("Alege datele sejurului");

    fireEvent.change(screen.getByLabelText("Sosire"), { target: { value: "2027-06-01" } });
    fireEvent.change(screen.getByLabelText("Plecare"), { target: { value: "2027-06-03" } });
    expect(summary).toHaveTextContent("2 nopți");

    fireEvent.click(screen.getByRole("button", { name: "Calculează prețul" }));
    await waitFor(() => expect(summary).toHaveTextContent("200"));

    //a changed stay drops the old figure instead of showing a stale one
    fireEvent.change(screen.getByLabelText("Plecare"), { target: { value: "2027-06-05" } });
    expect(summary).not.toHaveTextContent("200");
  });
});

describe("booking form steps", () => {
  it("groups the fields into the three named steps", () => {
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    for (const step of ["Sejurul", "Datele tale", "Confirmare"]) {
      expect(screen.getByRole("group", { name: step })).toBeInTheDocument();
    }
    expect(within(screen.getByRole("group", { name: "Datele tale" })).getByLabelText("Email")).toBeInTheDocument();
    expect(within(screen.getByRole("group", { name: "Sejurul" })).getByLabelText("Sosire")).toBeInTheDocument();
    //the title stays the only second level heading on the page
    expect(screen.getAllByRole("heading", { level: 2 })).toHaveLength(1);
  });

  it("replaces the form with the answer and moves the focus to it", async () => {
    mocks.createReservation.mockResolvedValue({ status: "PENDING", guestReservationUrl: "http://localhost:3000/reservations/opaque" });
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));

    const done = await screen.findByRole("status");
    expect(done).toHaveTextContent("În așteptarea confirmării");
    expect(done).toHaveFocus();
    expect(screen.queryByLabelText("Nume complet")).toBeNull();
    expect(screen.getByRole("link", { name: "Vezi cererea de rezervare" })).toHaveAttribute("href", "http://localhost:3000/reservations/opaque");
  });

  it("keeps the form in place after a failed request so the guest can try again", async () => {
    mocks.createReservation.mockRejectedValue(new Error("boom"));
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    fireEvent.change(screen.getByLabelText("Nume complet"), { target: { value: "Guest" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "guest@example.com" } });
    fireEvent.click(screen.getByLabelText("Accept termenii sejurului."));
    fireEvent.click(screen.getByLabelText("Accept politica de anulare."));
    fireEvent.click(screen.getByLabelText("Accept notificarea de confidențialitate."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea de rezervare" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("boom");
    expect(screen.getByLabelText("Nume complet")).toHaveValue("Guest");
  });
});
