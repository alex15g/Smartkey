import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DevicesSection } from "@/components/owner/DevicesSection";
import { historyFields, historyRows } from "@/components/owner/device-history";
import type { KeyBox } from "@/components/owner/KeyBoxPanel";
import type { OwnerContext } from "@/components/owner/owner-shared";

afterEach(() => cleanup());

const box: KeyBox = {
  id: "b1", deviceId: "box-1", name: "Cutia principală", online: true, mode: "ONLINE", lastSeenAt: null,
  firmwareVersion: "1.2.0", slots: [{ slotNumber: 1, cabinId: "c1", keyState: "IN_BOX", doorState: "CLOSED" }],
};

//the shapes below are the ones of DeviceEventResponse and DeviceCommandResponse
const alerts = [
  { eventId: "e2", type: "STAFF_CARD_REJECTED", slotNumber: 1, occurredAt: "2027-06-01T10:30:00Z", detail: null },
  { eventId: "e1", type: "DEVICE_OFFLINE", slotNumber: null, occurredAt: "2027-06-01T10:00:00Z", detail: "last will" },
];
const commands = [
  { id: "k1", type: "UNLOCK", slotNumber: 1, status: "ACKED", attempts: 1, createdAt: "2027-06-01T11:00:00Z", expiresAt: "2027-06-01T11:01:30Z", ackedAt: "2027-06-01T11:00:02Z" },
  { id: "k2", type: "DENY", slotNumber: 1, status: "EXPIRED", attempts: 3, createdAt: "2027-06-01T12:00:00Z", expiresAt: "2027-06-01T12:01:30Z", ackedAt: null },
];

function setup() {
  const answers: Record<string, unknown> = {
    "key-boxes/b1/alerts?limit=50": alerts,
    "key-boxes/b1/events?limit=50": alerts.slice(1),
    "key-boxes/b1/commands?limit=50": commands,
    "key-boxes/b1/mqtt-credentials": { username: "box-1", status: "PENDING", version: 0, issuedAt: null, revokedAt: null, lastError: null },
    "key-boxes/b1/backup-codes": [],
  };
  const request = vi.fn(async (path: string) => {
    if (path in answers) return answers[path];
    throw new Error(`unexpected ${path}`);
  });
  const ctx = { request, cabins: [{ id: "c1", name: "Cabana Brad" }] } as unknown as OwnerContext;
  render(<DevicesSection ctx={ctx} boxes={[box]} setBoxes={vi.fn()} templates={[]} setTemplates={vi.fn()} messages={[]} />);
}

//the history is the last card of the section, the message log above it has its own table
function historyTable() {
  const heading = screen.getByRole("heading", { name: "Istoric selectat" });
  return within(heading.closest("article") as HTMLElement);
}

describe("device history table", () => {
  it("shows the type, slot, time and detail of an alert instead of dashes", async () => {
    setup();
    fireEvent.click(screen.getByRole("button", { name: "Alerte" }));
    const table = historyTable();
    const rejected = (await table.findByText("Card de personal respins")).closest("tr") as HTMLElement;
    expect(within(rejected).getByText("1")).toHaveAttribute("data-label", "Slot");
    expect(rejected.querySelector('[data-label="Moment"]')).toHaveTextContent(/2027/);
    for (const header of ["Tip", "Moment", "Slot", "Detalii"]) {
      expect(table.getByRole("columnheader", { name: header })).toBeInTheDocument();
    }
    const offline = table.getByText("Cutie offline").closest("tr") as HTMLElement;
    expect(within(offline).getByText("last will")).toBeInTheDocument();
    //a device level event has no slot, only that cell stays empty
    expect(offline.querySelector('[data-label="Slot"]')).toHaveTextContent("—");
  });

  it("shows the events with the same columns", async () => {
    setup();
    fireEvent.click(screen.getByRole("button", { name: "Istoric evenimente" }));
    const table = historyTable();
    expect(await table.findByText("Cutie offline")).toBeInTheDocument();
    expect(table.queryByRole("columnheader", { name: "Stare" })).toBeNull();
  });

  it("shows a command with its type, status, creation and confirmation time", async () => {
    setup();
    fireEvent.click(screen.getByRole("button", { name: "Comenzi" }));
    const table = historyTable();
    const unlock = (await table.findByText("Deblocare")).closest("tr") as HTMLElement;
    expect(unlock.querySelector('[data-label="Stare"]')).toHaveTextContent("Confirmată de cutie");
    expect(unlock.querySelector('[data-label="Creat la"]')).toHaveTextContent(/2027/);
    expect(unlock.querySelector('[data-label="Confirmat la"]')).toHaveTextContent(/2027/);
    const denied = table.getByText("Acces refuzat").closest("tr") as HTMLElement;
    expect(denied.querySelector('[data-label="Stare"]')).toHaveTextContent("Expirată");
    //a command that was never confirmed has no confirmation time
    expect(denied.querySelector('[data-label="Confirmat la"]')).toHaveTextContent("—");
  });
});

describe("device history rows", () => {
  it("picks the columns of the api per kind", () => {
    expect(historyFields("alerts")).toEqual(["type", "occurredAt", "slotNumber", "detail"]);
    expect(historyFields("events")).toEqual(historyFields("alerts"));
    expect(historyFields("commands")).toEqual(["type", "slotNumber", "status", "createdAt", "ackedAt"]);
  });

  it("translates the codes in english and keeps an unknown code as it is", () => {
    const rows = historyRows([{ eventId: "e1", type: "STAFF_CARD_REJECTED" }, { eventId: "e2", type: "FUTURE_EVENT" }], "alerts", "en");
    expect(rows.map((row) => row.type)).toEqual(["Staff card rejected", "FUTURE_EVENT"]);
    expect(rows.map((row) => row.id)).toEqual(["e1", "e2"]);
    const [command] = historyRows([{ id: "k1", type: "SYNC_CODES", status: "FAILED" }], "commands", "en");
    expect(command).toMatchObject({ type: "Code sync", status: "Failed" });
  });
});
