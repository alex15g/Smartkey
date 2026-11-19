import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import {
  ReservationDeviceState, SlotStateLine, doorStateLabel, firmwareLabel, keyStateLabel, modeLabel,
} from "@/components/owner/DeviceStateBadges";

afterEach(cleanup);

describe("device state labels", () => {
  it("maps key states to romanian labels", () => {
    expect(keyStateLabel("IN_BOX")).toBe("Cheia este în cutie");
    expect(keyStateLabel("WITH_GUEST")).toBe("Cheia este la oaspete");
    expect(keyStateLabel("UNKNOWN")).toBe("Stare cheie necunoscută");
  });

  it("maps door states to romanian labels", () => {
    expect(doorStateLabel("OPEN")).toBe("Ușa este deschisă");
    expect(doorStateLabel("CLOSED")).toBe("Ușa este închisă");
    expect(doorStateLabel("UNKNOWN")).toBe("Stare ușă necunoscută");
  });

  it("falls back for null, undefined and unrecognised values", () => {
    for (const value of [null, undefined, "", "SOMETHING_NEW"]) {
      expect(keyStateLabel(value)).toBe("Stare cheie necunoscută");
      expect(doorStateLabel(value)).toBe("Stare ușă necunoscută");
      expect(modeLabel(value)).toBe("Mod necunoscut");
    }
  });

  it("maps box modes", () => {
    expect(modeLabel("ONLINE")).toBe("Mod normal");
    expect(modeLabel("DEGRADED")).toBe("Mod degradat (verificare locală)");
  });

  it("shows the firmware version or an unknown fallback", () => {
    expect(firmwareLabel("1.4.2")).toBe("Firmware: 1.4.2");
    expect(firmwareLabel(null)).toBe("Firmware: necunoscut");
    expect(firmwareLabel(undefined)).toBe("Firmware: necunoscut");
    expect(firmwareLabel("  ")).toBe("Firmware: necunoscut");
  });
});

describe("device state components", () => {
  it("renders a slot line with cabin and states", () => {
    render(<ul><SlotStateLine slotNumber={2} cabinName="Cabana Brad" keyState="WITH_GUEST" doorState="OPEN" /></ul>);
    const line = screen.getByTestId("slot-2");
    expect(line).toHaveTextContent("Slot 2 · Cabana Brad · Cheia este la oaspete · Ușa este deschisă");
  });

  it("renders an unassigned slot with unknown states", () => {
    render(<ul><SlotStateLine slotNumber={3} keyState={null} doorState={undefined} /></ul>);
    expect(screen.getByTestId("slot-3")).toHaveTextContent("Slot 3 · neatribuit · Stare cheie necunoscută · Stare ușă necunoscută");
  });

  it("renders the reservation block with box status and firmware", () => {
    render(<ReservationDeviceState online={false} firmwareVersion="2.0.1" keyState="IN_BOX" doorState="CLOSED" />);
    const block = screen.getByTestId("reservation-device-state");
    expect(block).toHaveTextContent("Cheia este în cutie · Ușa este închisă · Cutie offline · Firmware: 2.0.1");
  });

  it("renders the reservation block with fallbacks", () => {
    render(<ReservationDeviceState online firmwareVersion={null} />);
    expect(screen.getByTestId("reservation-device-state")).toHaveTextContent(
      "Stare cheie necunoscută · Stare ușă necunoscută · Cutie online · Firmware: necunoscut");
  });
});
