import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReservationDeviceState } from "@/components/owner/DeviceStateBadges";
import { AuditSection } from "@/components/owner/AuditSection";
import { OwnerSidebar } from "@/components/owner/OwnerSidebar";
import { Rows } from "@/components/owner/OwnerFormParts";
import { StaffIncidentForm } from "@/components/owner/StaffIncidentForm";
import type { OwnerContext } from "@/components/owner/owner-shared";
import { ToastProvider, useToast } from "@/components/ui/Toast";

afterEach(() => cleanup());

describe("generic table", () => {
  it("shows status columns as badges and titles columns in romanian", () => {
    render(<Rows rows={[{ id: "1", guestName: "Ana", paymentStatus: "DEPOSIT_PAID", status: "CONFIRMED" }]} empty="gol"
      fields={["guestName", "paymentStatus", "status"]} badges={{ paymentStatus: "payment", status: "reservation" }} />);
    expect(screen.getByRole("columnheader", { name: "Oaspete" })).toBeInTheDocument();
    expect(screen.getByRole("columnheader", { name: "Plată" })).toBeInTheDocument();
    expect(screen.getByText("Avans plătit")).toHaveClass("badge-info");
    expect(screen.getByText("Confirmată")).toHaveClass("badge-info");
  });

  it("keeps plain text for columns without a badge and unknown column names", () => {
    render(<Rows rows={[{ id: "1", status: "CONFIRMED", extra: "x" }]} empty="gol" fields={["status", "extra"]} />);
    expect(screen.getByRole("columnheader", { name: "extra" })).toBeInTheDocument();
    expect(screen.getByText("CONFIRMED")).not.toHaveClass("badge");
  });

  it("scrolls inside its own container on narrow screens", () => {
    const { container } = render(<Rows rows={[{ id: "1", name: "Ana" }]} empty="gol" fields={["name"]} />);
    expect(container.firstElementChild).toHaveClass("overflow-x-auto");
  });
});

describe("device state", () => {
  it("renders the box state as a badge without changing the text", () => {
    render(<ReservationDeviceState online={false} keyState="IN_BOX" doorState="CLOSED" />);
    expect(screen.getByText("Cutie offline")).toHaveClass("badge-neutral");
    render(<ReservationDeviceState online keyState="IN_BOX" doorState="CLOSED" />);
    expect(screen.getByText("Cutie online")).toHaveClass("badge-ok");
  });
});

describe("sticky mobile menu bar", () => {
  it("keeps the accessible name and shows the open section", () => {
    render(<OwnerSidebar active="payments" onSelect={() => undefined} />);
    const toggle = screen.getByRole("button", { name: "Meniu" });
    expect(toggle).toHaveTextContent("Plăți");
    expect(toggle).toHaveClass("owner-menu-toggle");
  });
});

describe("section loading", () => {
  it("shows a skeleton until the audit rows arrive", async () => {
    let finish: (rows: unknown[]) => void = () => undefined;
    const request = vi.fn(() => new Promise((resolve) => { finish = resolve; }));
    const ctx = {
      accessToken: "token", request, cabins: [], property: { timezone: "Europe/Bucharest" }, selectedCabin: "", from: "2026-11-01", to: "2026-12-01",
      setFrom: vi.fn(), setTo: vi.fn(), setError: vi.fn(), setNotice: vi.fn(), run: vi.fn(), act: vi.fn(), selectedRangeQuery: vi.fn(),
      load: vi.fn(), refreshReservations: vi.fn(), refreshOverview: vi.fn(),
    } as unknown as OwnerContext;
    render(<AuditSection ctx={ctx} />);
    expect(await screen.findByTestId("skeleton-group")).toHaveAttribute("aria-busy", "true");
    expect(screen.queryByText("Nu există acțiuni în perioada selectată.")).not.toBeInTheDocument();
    await act(async () => { finish([]); });
    await waitFor(() => expect(screen.queryByTestId("skeleton-group")).not.toBeInTheDocument());
    expect(screen.getByText("Nu există acțiuni în perioada selectată.")).toBeInTheDocument();
  });
});

describe("staff incidents", () => {
  it("shows the incident status as a badge", async () => {
    const request = vi.fn(async (path: string) => path.startsWith("staff/incidents")
      ? [{ id: "i1", cabinId: "c1", cabinName: "Brad", title: "Robinet", status: "IN_PROGRESS", createdAt: "2026-11-20T10:00:00Z" }] : []);
    render(<StaffIncidentForm cabins={[{ id: "c1", name: "Brad" }]} request={request as never} />);
    expect(await screen.findByText("În lucru", { selector: ".badge" })).toHaveClass("badge-info");
  });
});

describe("toasts keep inline form messages intact", () => {
  function Both() {
    const { notify } = useToast();
    return <div>
      <button type="button" onClick={() => notify("Modificările au fost salvate.")}>save</button>
      <p role="status">Mesaj inline</p>
    </div>;
  }

  it("does not add a second status role next to an inline message", () => {
    render(<ToastProvider><Both /></ToastProvider>);
    fireEvent.click(screen.getByRole("button", { name: "save" }));
    expect(screen.getByRole("status")).toHaveTextContent("Mesaj inline");
    expect(screen.getByTestId("toast")).toHaveTextContent("Modificările au fost salvate.");
  });
});
