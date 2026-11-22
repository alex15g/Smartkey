import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PricingSection } from "@/components/owner/PricingSection";
import type { OwnerContext } from "@/components/owner/owner-shared";

afterEach(() => cleanup());

//act receives the form event and a reader, the reader result is what the page sends to the api
function renderPricing(pricing: Record<string, string>) {
  const sent: Record<string, unknown>[] = [];
  const act = vi.fn(async (event: { preventDefault: () => void; currentTarget: HTMLFormElement }, _path: string, _method: string, read: (data: FormData) => unknown) => {
    event.preventDefault();
    sent.push(read(new FormData(event.currentTarget)) as Record<string, unknown>);
  });
  const ctx = {
    accessToken: "token", request: vi.fn(async () => []), cabins: [], property: null, selectedCabin: "cabin-1", from: "", to: "",
    setFrom: vi.fn(), setTo: vi.fn(), setError: vi.fn(), setNotice: vi.fn(), run: vi.fn(), act, selectedRangeQuery: vi.fn(),
    load: vi.fn(), refreshReservations: vi.fn(), refreshOverview: vi.fn(),
  } as unknown as OwnerContext;
  render(<PricingSection ctx={ctx} pricing={pricing} seasons={[]} setSeasons={vi.fn()} setSelectedCabin={vi.fn()} />);
  return { sent };
}

describe("weekend rate in the pricing form", () => {
  it("shows an empty field and saves null while the weekend rate is not set", () => {
    const { sent } = renderPricing({ baseNightPrice: "200", weekendNightPrice: "0.00" });

    expect((screen.getAllByLabelText("Tarif weekend")[0] as HTMLInputElement).value).toBe("");
    fireEvent.click(screen.getByRole("button", { name: "Salvează tarifele" }));

    expect(sent[0].weekendNightPrice).toBeNull();
    expect(sent[0].baseNightPrice).toBe(200);
  });

  it("saves a real weekend rate as a number", () => {
    const { sent } = renderPricing({ baseNightPrice: "200", weekendNightPrice: "250.00" });

    expect((screen.getAllByLabelText("Tarif weekend")[0] as HTMLInputElement).value).toBe("250.00");
    fireEvent.click(screen.getByRole("button", { name: "Salvează tarifele" }));

    expect(sent[0].weekendNightPrice).toBe(250);
  });
});
