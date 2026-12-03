import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { LocaleProvider } from "@/lib/i18n/context";
import { statusLabel, statusTone, type StatusKind } from "@/lib/status";

afterEach(() => cleanup());

describe("statusTone", () => {
  it("maps reservation, payment, device, deposit, cleaning and maintenance codes", () => {
    expect(statusTone("reservation", "CONFIRMED")).toBe("info");
    expect(statusTone("reservation", "PENDING")).toBe("warn");
    expect(statusTone("reservation", "CHECKED_IN")).toBe("ok");
    expect(statusTone("reservation", "CANCELLED")).toBe("neutral");
    expect(statusTone("reservation", "OVERDUE")).toBe("danger");
    expect(statusTone("reservation", "NO_SHOW")).toBe("neutral");
    expect(statusTone("payment", "UNPAID")).toBe("danger");
    expect(statusTone("payment", "DEPOSIT_PAID")).toBe("info");
    expect(statusTone("payment", "PAID")).toBe("ok");
    expect(statusTone("device", "ONLINE")).toBe("ok");
    expect(statusTone("device", "OFFLINE")).toBe("neutral");
    expect(statusTone("device", "DEGRADED")).toBe("warn");
    expect(statusTone("device", "TAMPER")).toBe("danger");
    expect(statusTone("device", "ALERT")).toBe("danger");
    expect(statusTone("deposit", "RETURNED")).toBe("ok");
    expect(statusTone("cleaning", "TO_CLEAN")).toBe("warn");
    expect(statusTone("maintenance", "RESOLVED")).toBe("ok");
  });

  it("maps the cabin states of the dashboard and the message states of the outbox", () => {
    expect(statusTone("cabin", "FREE")).toBe("ok");
    expect(statusTone("cabin", "OCCUPIED")).toBe("info");
    expect(statusTone("cabin", "TO_CLEAN")).toBe("warn");
    expect(statusTone("cabin", "ALERT")).toBe("danger");
    expect(statusTone("message", "SENT")).toBe("ok");
    expect(statusTone("message", "FAILED")).toBe("danger");
    expect(statusTone("message", "RETRYING")).toBe("warn");
    expect(statusTone("message", "CANCELLED")).toBe("neutral");
    expect(statusLabel("OCCUPIED", "ro")).toBe("Ocupată");
    expect(statusLabel("FAILED", "en")).toBe("Failed");
  });

  it("uses the kind to pick the tone for a shared code", () => {
    expect(statusTone("payment", "PENDING")).toBe("warn");
    expect(statusTone("maintenance", "IN_PROGRESS")).toBe("info");
    expect(statusTone("cleaning", "IN_PROGRESS")).toBe("info");
  });

  it("falls back to neutral for unknown codes", () => {
    expect(statusTone("reservation", "SOMETHING_NEW")).toBe("neutral");
  });
});

describe("statusLabel", () => {
  it("has a label in both languages for every known code", () => {
    const codes = ["PENDING", "CONFIRMED", "CHECKED_IN", "CHECKED_OUT", "CANCELLED", "REJECTED", "OVERDUE", "NO_SHOW", "UNPAID", "NOT_RECORDED", "PARTIAL",
      "DEPOSIT_PAID", "PAID", "ONLINE", "OFFLINE", "DEGRADED", "ALERT", "TAMPER", "COLLECTED", "RETURNED", "WITHHELD", "PARTIALLY_WITHHELD",
      "TO_CLEAN", "IN_PROGRESS", "CLEAN", "OPEN", "RESOLVED", "FREE", "OCCUPIED", "SCHEDULED", "PROCESSING", "SENT", "RETRYING", "FAILED"];
    for (const code of codes) {
      expect(statusLabel(code, "ro"), code).not.toBe(code);
      expect(statusLabel(code, "en"), code).not.toBe(code);
    }
  });

  it("keeps unknown codes as they come from the api", () => {
    expect(statusLabel("SOMETHING_NEW", "ro")).toBe("SOMETHING_NEW");
  });
});

describe("StatusBadge", () => {
  it("shows the romanian label and tone by default", () => {
    render(<StatusBadge kind="reservation" status="CONFIRMED" />);
    const badge = screen.getByText("Confirmată");
    expect(badge).toHaveClass("badge", "badge-info");
    expect(badge).toHaveAttribute("data-status", "CONFIRMED");
  });

  it("follows the language of the page", () => {
    render(<LocaleProvider locale="en"><StatusBadge kind="payment" status="DEPOSIT_PAID" /></LocaleProvider>);
    expect(screen.getByText("Deposit paid")).toHaveClass("badge-info");
  });

  it("lets a page override the label and keeps the tone", () => {
    render(<StatusBadge kind="reservation" status="PENDING" label="În așteptarea confirmării" />);
    expect(screen.getByText("În așteptarea confirmării")).toHaveClass("badge-warn");
  });

  it("renders an unknown status as neutral text, never as an empty badge", () => {
    render(<StatusBadge kind="device" status="MYSTERY" />);
    expect(screen.getByText("MYSTERY")).toHaveClass("badge-neutral");
  });

  it("never adds a live region role, so form messages stay the only status in the page", () => {
    const kinds: StatusKind[] = ["reservation", "payment", "device", "deposit", "cleaning", "maintenance", "cabin", "message"];
    render(<div>{kinds.map((kind) => <StatusBadge key={kind} kind={kind} status="PENDING" />)}</div>);
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});
