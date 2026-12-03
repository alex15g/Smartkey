import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { RecurringTask, RecurringTasksPanel } from "@/components/owner/RecurringTasksPanel";
import { SecurityDeposit, SecurityDepositPanel } from "@/components/owner/SecurityDepositPanel";
import type { TradeContact } from "@/components/owner/TradeContactsPanel";

afterEach(() => cleanup());

type Call = [string, RequestInit | undefined];
const calls = (request: ReturnType<typeof vi.fn>) => request.mock.calls as unknown as Call[];

const reservations = [
  { id: "r-1", cabinName: "Cabana 1", guestName: "Ion", checkIn: "2026-12-01T12:00:00Z", status: "CONFIRMED" },
  { id: "r-2", cabinName: "Cabana 2", guestName: "Maria", checkIn: "2026-12-05T12:00:00Z", status: "PENDING" },
  { id: "r-3", cabinName: "Cabana 3", guestName: "Dan", checkIn: "2026-12-07T12:00:00Z", status: "CANCELLED" },
  { id: "r-4", cabinName: "Cabana 4", guestName: "Eva", checkIn: "2026-12-09T12:00:00Z", status: "NO_SHOW" },
];

const deposit = (overrides: Partial<SecurityDeposit> = {}): SecurityDeposit => ({
  id: "d-1", reservationId: "r-9", cabinName: "Cabana 9", guestName: "Ana", checkInAt: "2026-12-01T12:00:00Z",
  checkOutAt: "2026-12-03T12:00:00Z", amount: 200, currency: "EUR", status: "PENDING", withheldAmount: 0, ownerNote: null, ...overrides,
});

describe("security deposit panel", () => {
  function panel(list: SecurityDeposit[], fail = false) {
    const request = vi.fn(async (path: string, init?: RequestInit) => {
      if (fail && init?.method) throw new Error("only a pending deposit can be collected");
      if (path === "security-deposits" && !init?.method) return list;
      return {};
    });
    render(<SecurityDepositPanel reservations={reservations} request={request as never} />);
    return request;
  }

  it("offers only reservations that can have a deposit and shows the existing deposits", async () => {
    panel([deposit()]);
    expect(await screen.findByText(/Cabana 9 · Ana · 200.00 EUR/)).toBeInTheDocument();
    const options = within(screen.getByLabelText("Rezervare")).getAllByRole("option").map((option) => option.textContent);
    expect(options.some((text) => text?.includes("Ion"))).toBe(true);
    expect(options.some((text) => text?.includes("Maria"))).toBe(false);
    expect(options.some((text) => text?.includes("Dan"))).toBe(false);
  });

  it("does not offer a no-show reservation for a deposit", async () => {
    panel([]);
    await screen.findByLabelText("Rezervare");
    const options = within(screen.getByLabelText("Rezervare")).getAllByRole("option").map((option) => option.textContent);
    expect(options.some((text) => text?.includes("Eva"))).toBe(false);
    expect(options.some((text) => text?.includes("Ion"))).toBe(true);
  });

  it("creates a deposit with the chosen reservation and amount", async () => {
    const request = panel([]);
    await screen.findByText("Nu există garanții.");
    fireEvent.change(screen.getByLabelText("Rezervare"), { target: { value: "r-1" } });
    fireEvent.change(screen.getByLabelText("Sumă"), { target: { value: "150" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează garanția" }));
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "POST")).toBe(true));
    const post = calls(request).find(([, init]) => init?.method === "POST")!;
    expect(post[0]).toBe("security-deposits");
    expect(JSON.parse(String(post[1]?.body))).toMatchObject({ reservationId: "r-1", amount: 150, currency: "EUR" });
  });

  it("collects and deletes a pending deposit", async () => {
    const request = panel([deposit()]);
    fireEvent.click(await screen.findByRole("button", { name: "Marchează încasată" }));
    await waitFor(() => expect(calls(request).some(([path]) => path === "security-deposits/d-1/collect")).toBe(true));
    fireEvent.click(screen.getByRole("button", { name: "Șterge garanția" }));
    await waitFor(() => expect(calls(request).some(([path, init]) => path === "security-deposits/d-1" && init?.method === "DELETE")).toBe(true));
  });

  it("settles a collected deposit with a partial withholding", async () => {
    const request = panel([deposit({ status: "COLLECTED" })]);
    await screen.findByText("Încasată");
    fireEvent.change(screen.getByLabelText("Rezultat"), { target: { value: "PARTIALLY_WITHHELD" } });
    fireEvent.change(screen.getByLabelText("Sumă reținută (parțial)"), { target: { value: "50" } });
    fireEvent.click(screen.getByRole("button", { name: "Închide garanția" }));
    await waitFor(() => expect(calls(request).some(([path]) => path === "security-deposits/d-1/settle")).toBe(true));
    const post = calls(request).find(([path]) => path === "security-deposits/d-1/settle")!;
    expect(JSON.parse(String(post[1]?.body))).toMatchObject({ outcome: "PARTIALLY_WITHHELD", withheldAmount: 50 });
  });

  it("shows the withheld amount and the backend error", async () => {
    panel([deposit({ status: "PARTIALLY_WITHHELD", withheldAmount: 50 })]);
    expect(await screen.findByText(/reținut 50.00 EUR/)).toBeInTheDocument();
    cleanup();
    panel([deposit()], true);
    fireEvent.click(await screen.findByRole("button", { name: "Marchează încasată" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("only a pending deposit can be collected");
  });
});

describe("recurring tasks panel", () => {
  const contact: TradeContact = { id: "c-1", name: "Ion Instalator", trade: "Instalator", phone: null, email: null, notes: null, active: true };
  const task = (overrides: Partial<RecurringTask> = {}): RecurringTask => ({
    id: "t-1", cabinId: "cab-1", cabinName: "Cabana 1", title: "Detector fum", category: "Inspecție", description: null,
    contactId: null, contactName: null, currency: "EUR", intervalDays: 30, nextDueDate: "2026-12-10", active: true, ...overrides,
  });

  function panel(list: RecurringTask[], fail = false) {
    const request = vi.fn(async (path: string, init?: RequestInit) => {
      if (fail && init?.method) throw new Error("contact not found");
      if (path === "recurring-tasks" && !init?.method) return list;
      return {};
    });
    render(<RecurringTasksPanel cabins={[{ id: "cab-1", name: "Cabana 1" }]} contacts={[contact]} currency="RON" request={request as never} />);
    return request;
  }

  it("lists tasks with their cadence and next due date", async () => {
    panel([task({ contactName: "Ion Instalator", contactId: "c-1" })]);
    expect(await screen.findByText(/la fiecare 30 zile · următoarea scadență 2026-12-10/)).toBeInTheDocument();
    expect(screen.getByText("Meseriaș: Ion Instalator")).toBeInTheDocument();
  });

  it("creates a task with the property currency as default", async () => {
    const request = panel([]);
    await screen.findByText("Nu există sarcini recurente.");
    fireEvent.change(screen.getAllByLabelText("Cabană")[0], { target: { value: "cab-1" } });
    fireEvent.change(screen.getAllByLabelText("Titlu")[0], { target: { value: "Filtru apă" } });
    fireEvent.change(screen.getAllByLabelText("Categorie")[0], { target: { value: "Mentenanță" } });
    fireEvent.change(screen.getAllByLabelText("Interval (zile)")[0], { target: { value: "90" } });
    fireEvent.change(screen.getAllByLabelText("Următoarea scadență")[0], { target: { value: "2026-12-20" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează sarcina" }));
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "POST")).toBe(true));
    const post = calls(request).find(([, init]) => init?.method === "POST")!;
    expect(post[0]).toBe("recurring-tasks");
    expect(JSON.parse(String(post[1]?.body))).toMatchObject({
      cabinId: "cab-1", title: "Filtru apă", intervalDays: 90, nextDueDate: "2026-12-20", currency: "RON", contactId: null,
    });
  });

  it("toggles a task and edits it with PUT", async () => {
    const request = panel([task()]);
    fireEvent.click(await screen.findByRole("button", { name: "Dezactivează Detector fum" }));
    await waitFor(() => expect(calls(request).some(([path]) => path === "recurring-tasks/t-1/active")).toBe(true));
    const patch = calls(request).find(([path]) => path === "recurring-tasks/t-1/active")!;
    expect(patch[1]?.method).toBe("PATCH");
    expect(patch[1]?.body).toBe(JSON.stringify({ active: false }));

    fireEvent.click(screen.getByRole("button", { name: "Editează Detector fum" }));
    fireEvent.click(await screen.findByRole("button", { name: "Salvează" }));
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "PUT")).toBe(true));
    expect(calls(request).find(([, init]) => init?.method === "PUT")![0]).toBe("recurring-tasks/t-1");
  });

  it("offers activation for an inactive task and shows backend errors", async () => {
    panel([task({ active: false })], true);
    expect(await screen.findByText(/Detector fum \(inactivă\)/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Activează Detector fum" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("contact not found");
  });
});
