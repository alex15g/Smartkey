import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AvailabilityCalendar } from "@/components/public/AvailabilityCalendar";
import { CabinBooking } from "@/components/public/CabinBooking";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import type { StayRange } from "@/lib/stay-range";

const mocks = vi.hoisted(() => ({ availability: vi.fn() }));
vi.mock("@/lib/api/client", () => ({
  apiAvailability: mocks.availability,
  createReservation: vi.fn(),
  getQuote: vi.fn(),
}));

//fixed clock so the month shown does not depend on the real date
beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2027-06-02T10:00:00Z"));
  mocks.availability.mockReset();
  mocks.availability.mockImplementation((_slug: string, _cabin: string, from: string) => Promise.resolve({
    cabinId: "c", timezone: "Europe/Bucharest", from, to: from,
    unavailablePeriods: from === "2027-06-01" ? [{ checkIn: "2027-06-20", checkOut: "2027-06-22" }] : [],
  }));
});
afterEach(() => { cleanup(); vi.useRealTimers(); });

function Harness({ start = { checkIn: "", checkOut: "" } }: { start?: StayRange }) {
  const [range, setRange] = useState(start);
  return <><AvailabilityCalendar slug="s" cabinId="c" timezone="Europe/Bucharest" checkIn={range.checkIn} checkOut={range.checkOut} onSelect={setRange} />
    <output data-testid="range">{range.checkIn}|{range.checkOut}</output></>;
}

const day = (name: string) => screen.findByRole("button", { name: new RegExp(`^${name}:`) });

describe("availability calendar range selection", () => {
  it("explains the colours with a short legend", async () => {
    render(<Harness />);
    await day("10 iunie");

    expect(screen.getByText("Liber")).toBeInTheDocument();
    expect(screen.getByText("Ocupat")).toBeInTheDocument();
    expect(screen.getByText("Trecut")).toBeInTheDocument();
  });

  it("selects a range with two clicks and highlights the days between", async () => {
    render(<Harness />);
    fireEvent.click(await screen.findByRole("button", { name: /^10 iunie: disponibil/ }));
    fireEvent.click(await day("13 iunie"));
    expect(screen.getByTestId("range")).toHaveTextContent("2027-06-10|2027-06-13");
    expect(screen.getByRole("button", { name: /^11 iunie: în interval/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^10 iunie: selectat/ })).toHaveAttribute("aria-pressed", "true");
  });

  it("keeps the seven columns equal and the day cells square so a long month name or zoom cannot stretch them", async () => {
    render(<Harness />);
    const first = await screen.findByRole("button", { name: /^10 iunie:/ });
    expect(first.className).toContain("aspect-square");
    expect(first.className).toContain("min-w-0");
    const grid = first.parentElement!;
    expect(grid.className).toContain("grid-cols-[repeat(7,minmax(0,1fr))]");
  });

  it("disables blocked days for arrival and past days", async () => {
    render(<Harness />);
    expect(await day("20 iunie")).toBeDisabled();
    expect(await day("1 iunie")).toBeDisabled();
    expect(await day("2 iunie")).toBeEnabled();
  });

  it("rejects a range with a blocked night and keeps the arrival", async () => {
    render(<Harness />);
    fireEvent.click(await day("18 iunie"));
    fireEvent.click(await day("21 iunie"));
    expect(screen.getByRole("alert")).toHaveTextContent("Intervalul ales include date indisponibile.");
    expect(screen.getByTestId("range")).toHaveTextContent("2027-06-18|");
  });

  it("resets the selection", async () => {
    render(<Harness start={{ checkIn: "2027-06-05", checkOut: "2027-06-07" }} />);
    fireEvent.click(await screen.findByRole("button", { name: "Resetează selecția" }));
    expect(screen.getByTestId("range")).toHaveTextContent("|");
    expect(screen.getByTestId("range").textContent).toBe("|");
  });

  it("navigates months, requests the new month and blocks going before the current one", async () => {
    render(<Harness />);
    await day("10 iunie");
    expect(screen.getByRole("button", { name: "Luna anterioară" })).toBeDisabled();
    fireEvent.click(screen.getByRole("button", { name: "Luna următoare" }));
    await waitFor(() => expect(mocks.availability).toHaveBeenCalledWith("s", "c", "2027-07-01", "2027-08-01"));
    expect(await day("20 iulie")).toBeEnabled();
    expect(screen.getByRole("button", { name: "Luna anterioară" })).toBeEnabled();
  });

  it("checks blocked nights across months", async () => {
    mocks.availability.mockImplementation((_s: string, _c: string, from: string) => Promise.resolve({
      cabinId: "c", timezone: "Europe/Bucharest", from, to: from,
      unavailablePeriods: from === "2027-06-01" ? [{ checkIn: "2027-06-29", checkOut: "2027-07-02" }] : [],
    }));
    render(<Harness />);
    fireEvent.click(await day("25 iunie"));
    fireEvent.click(screen.getByRole("button", { name: "Luna următoare" }));
    fireEvent.click(await day("5 iulie"));
    expect(screen.getByRole("alert")).toHaveTextContent("indisponibile");
  });

  it("ignores a late response of a month that is no longer shown", async () => {
    const answers = new Map<string, () => void>();
    mocks.availability.mockImplementation((_s: string, _c: string, from: string) => new Promise((resolve) => {
      answers.set(from, () => resolve({ cabinId: "c", timezone: "Europe/Bucharest", from, to: from, unavailablePeriods: [] }));
    }));
    render(<Harness />);
    fireEvent.click(screen.getByRole("button", { name: "Luna următoare" }));
    await waitFor(() => expect(answers.has("2027-07-01")).toBe(true));
    answers.get("2027-07-01")!();
    fireEvent.click(await screen.findByRole("button", { name: /^10 iulie: disponibil/ }));
    //the june answer arrives after the july one
    await act(async () => { answers.get("2027-06-01")!(); await new Promise((done) => setTimeout(done, 0)); });
    expect(screen.getByRole("button", { name: /^12 iulie: disponibil/ })).toBeEnabled();
  });

  it("shows an error when availability cannot be loaded", async () => {
    mocks.availability.mockRejectedValue(new Error("down"));
    render(<Harness />);
    expect(await screen.findByRole("alert")).toHaveTextContent("nu este disponibil momentan");
  });
});

describe("cabin booking", () => {
  const property = { slug: "s", name: "P", location: "Brașov", checkInTime: "15:00:00", checkOutTime: "11:00:00",
    timezone: "Europe/Bucharest", currency: "EUR", termsVersion: "t", termsText: "", cancellationPolicyVersion: "c",
    cancellationPolicy: "", paymentMethods: [], featuredCabins: [] } as unknown as PublicProperty;
  const cabin = { id: "c", capacity: 4, timezone: "Europe/Bucharest", currency: "EUR" } as unknown as PublicCabin;

  it("fills the form inputs from the calendar and the calendar from the inputs", async () => {
    render(<CabinBooking property={property} cabin={cabin} initialCheckIn="" initialCheckOut="" initialGuests={2} />);
    fireEvent.click(await day("10 iunie"));
    fireEvent.click(await day("12 iunie"));
    expect(screen.getByLabelText("Sosire")).toHaveValue("2027-06-10");
    expect(screen.getByLabelText("Plecare")).toHaveValue("2027-06-12");
    fireEvent.change(screen.getByLabelText("Plecare"), { target: { value: "2027-06-14" } });
    expect(await day("14 iunie")).toHaveAttribute("aria-pressed", "true");
  });
});
