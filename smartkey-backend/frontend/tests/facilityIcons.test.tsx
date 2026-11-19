import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { FacilityIcon } from "@/components/public/FacilityIcon";
import { facilityIconKey } from "@/lib/facility-icons";

afterEach(cleanup);

describe("facility icons", () => {
  it("matches known facilities regardless of case and diacritics", () => {
    expect(facilityIconKey("Wi-Fi gratuit")).toBe("wifi");
    expect(facilityIconKey("Saună")).toBe("spa");
    expect(facilityIconKey("BUCĂTĂRIE echipată")).toBe("kitchen");
    expect(facilityIconKey("Aer condiționat")).toBe("ac");
    expect(facilityIconKey("Animale permise")).toBe("pets");
    expect(facilityIconKey("TV")).toBe("tv");
  });

  it("falls back to the default icon for unknown or empty text", () => {
    expect(facilityIconKey("Foișor")).toBe("default");
    expect(facilityIconKey("")).toBe("default");
  });

  it("renders a decorative svg", () => {
    render(<FacilityIcon facility="Parcare privată" />);
    const icon = document.querySelector("svg");
    expect(icon).toHaveAttribute("data-icon", "parking");
    expect(icon).toHaveAttribute("aria-hidden", "true");
    expect(screen.queryByRole("img")).toBeNull();
  });
});
