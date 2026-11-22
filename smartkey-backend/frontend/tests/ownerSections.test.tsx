import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AuditSection } from "@/components/owner/AuditSection";
import { CleaningSection } from "@/components/owner/CleaningSection";
import { MaintenanceSection } from "@/components/owner/MaintenanceSection";
import { NotificationsSection } from "@/components/owner/NotificationsSection";
import { Rows, formatValue } from "@/components/owner/OwnerFormParts";
import { TeamSection } from "@/components/owner/TeamSection";
import type { OwnerContext } from "@/components/owner/owner-shared";

vi.mock("@/components/owner/OwnerPhoto", () => ({
  OwnerPhoto: ({ src, alt }: { src: string; alt: string }) => <img src={src} alt={alt} />,
}));

afterEach(() => cleanup());

function context(responses: Record<string, unknown>) {
  const request = vi.fn(async (path: string) => {
    const key = Object.keys(responses).find((prefix) => path.startsWith(prefix));
    return key ? responses[key] : [];
  });
  const setError = vi.fn();
  const ctx = {
    accessToken: "token", request, cabins: [], property: null, selectedCabin: "", from: "2026-11-01", to: "2026-12-01",
    setFrom: vi.fn(), setTo: vi.fn(), setError, setNotice: vi.fn(), run: vi.fn(), act: vi.fn(), selectedRangeQuery: vi.fn(),
    load: vi.fn(), refreshReservations: vi.fn(), refreshOverview: vi.fn(),
  } as unknown as OwnerContext;
  return { ctx, request, setError };
}

const paths = (request: ReturnType<typeof vi.fn>) => (request.mock.calls as unknown as [string][]).map(([path]) => path);

describe("owner form parts", () => {
  it("formats empty values, booleans and timestamps", () => {
    expect(formatValue(null)).toBe("—");
    expect(formatValue("")).toBe("—");
    expect(formatValue(true)).toBe("Da");
    expect(formatValue(false)).toBe("Nu");
    expect(formatValue("plain")).toBe("plain");
    //minutes are shown, seconds are not
    expect(formatValue("2026-11-20T10:00:00Z")).toMatch(/^20\.11\.2026, \d{2}:\d{2}$/);
  });

  it("renders the empty message or a table", () => {
    const { rerender } = render(<Rows rows={[]} empty="Nimic aici" fields={["name"]} />);
    expect(screen.getByText("Nimic aici")).toBeInTheDocument();
    rerender(<Rows rows={[{ id: "1", name: "Ana" }]} empty="Nimic aici" fields={["name"]} />);
    expect(screen.getByText("Ana")).toBeInTheDocument();
    expect(screen.queryByText("Nimic aici")).not.toBeInTheDocument();
  });
});

describe("sections that load their own data on mount", () => {
  it("notifications loads the inbox", async () => {
    const { ctx, request } = context({ "owner/notifications": { items: [{ id: "n1", category: "X", title: "Alertă test", body: "b", entityType: "e", entityId: "i", createdAt: "2026-11-20T10:00:00Z", emailStatus: "SENT" }], unreadCount: 1 } });
    render(<NotificationsSection ctx={ctx} />);
    expect(await screen.findByRole("heading", { name: "Alertă test" })).toBeInTheDocument();
    expect(paths(request)).toEqual(["owner/notifications?limit=100"]);
    expect(screen.getByRole("button", { name: "Marchează ca citită" })).toBeInTheDocument();
  });

  it("team loads grants and invitations", async () => {
    const { ctx, request } = context({ "owner/team": { grants: [], invitations: [] } });
    render(<TeamSection ctx={ctx} />);
    expect(await screen.findByText("Nu există conturi de personal active.")).toBeInTheDocument();
    //the staff card panel of the same section loads its own list
    expect([...paths(request)].sort()).toEqual(["owner/team", "staff-cards"]);
    expect(await screen.findByText("Nu există carduri RFID înregistrate.")).toBeInTheDocument();
  });

  it("audit loads the selected range", async () => {
    const { ctx, request } = context({ "owner/audit": [] });
    render(<AuditSection ctx={{ ...ctx, property: { timezone: "Europe/Bucharest" } as never }} />);
    await waitFor(() => expect(request).toHaveBeenCalled());
    expect(paths(request)[0]).toMatch(/^owner\/audit\?.*limit=200/);
    expect(await screen.findByText("Nu există acțiuni în perioada selectată.")).toBeInTheDocument();
  });

  it("cleaning loads the tasks of the range", async () => {
    const { ctx, request } = context({ "cleaning/tasks": [] });
    render(<CleaningSection ctx={ctx} />);
    expect(await screen.findByText("Nu există sarcini de curățenie în perioada aleasă.")).toBeInTheDocument();
    expect(paths(request).some((path) => path.startsWith("cleaning/tasks?"))).toBe(true);
  });

  it("maintenance loads the tickets", async () => {
    const { ctx, request } = context({ "maintenance/tickets": [] });
    render(<MaintenanceSection ctx={ctx} contacts={[]} />);
    expect(await screen.findByText("Nu există tichete de mentenanță.")).toBeInTheDocument();
    expect(paths(request)).toContain("maintenance/tickets");
  });

  it("reports a load failure through setError", async () => {
    const { ctx, setError } = context({});
    (ctx.request as unknown as ReturnType<typeof vi.fn>).mockRejectedValue(new Error("boom"));
    render(<NotificationsSection ctx={ctx} />);
    await waitFor(() => expect(setError).toHaveBeenCalledWith("boom"));
  });
});
