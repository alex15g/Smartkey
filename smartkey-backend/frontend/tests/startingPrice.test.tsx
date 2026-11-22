import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CabinCard } from "@/components/public/CabinCard";
import type { PublicCabin } from "@/lib/api/types";
import { LocaleProvider } from "@/lib/i18n/context";
import { en } from "@/lib/i18n/en";
import { ro } from "@/lib/i18n/ro";

vi.mock("next/image", () => ({ default: (props: { alt: string }) => <span role="img" aria-label={props.alt} /> }));

const cabin: PublicCabin = {
  id: "c1", propertySlug: "p", propertyName: "Pensiune", location: "Brașov", name: "Cabana Lac", description: "Lângă lac",
  capacity: 4, facilities: ["Wi-Fi"], houseRules: "", timezone: "Europe/Bucharest", currency: "EUR", checkInTime: "15:00:00",
  checkOutTime: "11:00:00", photos: [], startingPricePerNight: 180, startingPriceCurrency: "RON",
};

afterEach(cleanup);

describe("starting price on the cabin card", () => {
  it("shows the lowest nightly price in Romanian", () => {
    render(<LocaleProvider locale="ro"><CabinCard cabin={cabin} /></LocaleProvider>);

    expect(screen.getByTestId("cabin-starting-price").textContent).toMatch(/^De la\s+180,00\s+RON \/ noapte$/);
  });

  it("shows the lowest nightly price in English", () => {
    render(<LocaleProvider locale="en"><CabinCard cabin={cabin} /></LocaleProvider>);

    expect(screen.getByTestId("cabin-starting-price").textContent).toMatch(/^From\s+RON\s*180\.00 \/ night$/);
  });

  it("shows nothing while the cabin has no price", () => {
    render(<LocaleProvider locale="ro"><CabinCard cabin={{ ...cabin, startingPricePerNight: null, startingPriceCurrency: null }} /></LocaleProvider>);

    expect(screen.queryByTestId("cabin-starting-price")).toBeNull();
  });

  it("shows nothing while the price is zero, a zero is not a real price", () => {
    render(<LocaleProvider locale="ro"><CabinCard cabin={{ ...cabin, startingPricePerNight: 0 }} /></LocaleProvider>);

    expect(screen.queryByTestId("cabin-starting-price")).toBeNull();
  });

  it("works with an older api answer that has no price fields", () => {
    const legacy: PublicCabin = { ...cabin };
    delete legacy.startingPricePerNight;
    delete legacy.startingPriceCurrency;
    render(<LocaleProvider locale="ro"><CabinCard cabin={legacy} /></LocaleProvider>);

    expect(screen.queryByTestId("cabin-starting-price")).toBeNull();
    expect(screen.getByText("Cabana Lac")).toBeTruthy();
  });

  it("keeps the new labels in both languages", () => {
    for (const key of ["cabinCard.from", "guest.amounts.title", "guest.amounts.total", "guest.amounts.paid", "guest.amounts.due", "guest.amounts.settled"] as const) {
      expect(ro[key]).toBeTruthy();
      expect(en[key]).toBeTruthy();
    }
  });
});
