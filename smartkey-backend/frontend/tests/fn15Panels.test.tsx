import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ChecklistTemplateEditor } from "@/components/owner/ChecklistTemplateEditor";
import { IncidentsPanel } from "@/components/owner/IncidentsPanel";
import { StaffIncidentForm } from "@/components/owner/StaffIncidentForm";
import { TaskChecklistPanel } from "@/components/owner/TaskChecklistPanel";
import { TradeContact, TradeContactsPanel } from "@/components/owner/TradeContactsPanel";

vi.mock("@/components/owner/OwnerPhoto", () => ({
  OwnerPhoto: ({ src, alt }: { src: string; alt: string }) => <img src={src} alt={alt} />,
}));

afterEach(() => cleanup());

type Call = [string, RequestInit | undefined];
const calls = (request: ReturnType<typeof vi.fn>) => request.mock.calls as unknown as Call[];

const contact = (overrides: Partial<TradeContact> = {}): TradeContact => ({
  id: "c-1", name: "Ion Instalator", trade: "Instalator", phone: "0700", email: null, notes: null, active: true, ...overrides,
});

describe("task checklist and photos", () => {
  const item = { id: "i-1", position: 0, label: "Aspirat", done: false, doneAt: null };
  const photo = { id: "p-1", url: "/api/cleaning/tasks/t-1/photos/p-1", contentType: "image/png", size: 10 };

  function panel(overrides: { canDelete?: boolean; fail?: boolean } = {}) {
    const request = vi.fn(async (path: string, init?: RequestInit) => {
      if (overrides.fail && init?.method === "PATCH") throw new Error("the cleaning checklist is not complete");
      if (path.endsWith("/checklist")) return [item];
      if (path.endsWith("/photos")) return init?.method === "POST" ? {} : [photo];
      if (init?.method === "PATCH") return [{ ...item, done: true }];
      return undefined;
    });
    render(<TaskChecklistPanel taskId="t-1" base="cleaning/tasks" request={request as never} canDeletePhotos={overrides.canDelete} />);
    return request;
  }

  it("lists the snapshot items and the private photos", async () => {
    panel();
    expect(await screen.findByLabelText("Aspirat")).not.toBeChecked();
    expect(screen.getByRole("img", { name: "Fotografie din timpul curățeniei" })).toHaveAttribute("src", photo.url);
  });

  it("saves a ticked item and shows the returned list", async () => {
    const request = panel();
    fireEvent.click(await screen.findByLabelText("Aspirat"));
    await waitFor(() => expect(screen.getByLabelText("Aspirat")).toBeChecked());
    const patch = calls(request).find(([, init]) => init?.method === "PATCH")!;
    expect(patch[0]).toBe("cleaning/tasks/t-1/checklist/i-1");
    expect(patch[1]?.body).toBe(JSON.stringify({ done: true }));
  });

  it("shows the backend message when saving fails", async () => {
    panel({ fail: true });
    fireEvent.click(await screen.findByLabelText("Aspirat"));
    expect(await screen.findByRole("alert")).toHaveTextContent("the cleaning checklist is not complete");
  });

  it("uploads the chosen image as multipart form data", async () => {
    const request = panel();
    const input = await screen.findByLabelText(/Adaugă fotografie/);
    const file = new File(["png"], "photo.png", { type: "image/png" });
    fireEvent.change(input, { target: { files: [file] } });
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "POST")).toBe(true));
    const post = calls(request).find(([, init]) => init?.method === "POST")!;
    expect(post[0]).toBe("cleaning/tasks/t-1/photos");
    expect((post[1]?.body as FormData).get("file")).toBe(file);
  });

  it("offers photo deletion to the owner only", async () => {
    const request = panel({ canDelete: true });
    fireEvent.click(await screen.findByRole("button", { name: "Șterge fotografia" }));
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "DELETE")).toBe(true));
    cleanup();
    panel({ canDelete: false });
    await screen.findByLabelText("Aspirat");
    expect(screen.queryByRole("button", { name: "Șterge fotografia" })).toBeNull();
  });
});

describe("checklist template editor", () => {
  it("saves one item per non-blank line with the required switch", async () => {
    const request = vi.fn(async (_path: string, init?: RequestInit) => (init?.method === "PUT" ? {} : { items: ["Vechi"], required: false }));
    render(<ChecklistTemplateEditor cabins={[{ id: "cab-1", name: "Cabana 1" }]} request={request as never} />);
    fireEvent.change(screen.getByLabelText("Cabană"), { target: { value: "cab-1" } });
    const text = await screen.findByLabelText(/Puncte de verificat/);
    await waitFor(() => expect(text).toHaveValue("Vechi"));
    fireEvent.change(text, { target: { value: "Aspirat\n\n  Gunoi  \n" } });
    fireEvent.click(screen.getByLabelText(/doar după bifarea/));
    fireEvent.click(screen.getByRole("button", { name: "Salvează lista" }));

    expect(await screen.findByRole("status")).toHaveTextContent("Lista de verificare a fost salvată.");
    const put = calls(request).find(([, init]) => init?.method === "PUT")!;
    expect(put[0]).toBe("cabins/cab-1/checklist");
    expect(JSON.parse(String(put[1]?.body))).toEqual({ items: ["Aspirat", "Gunoi"], required: true });
  });
});

describe("incidents", () => {
  const incident = {
    id: "inc-1", cabinId: "cab-1", cabinName: "Cabana 1", cleaningTaskId: null, reporterRole: "STAFF", title: "Geam spart",
    description: "la baie", status: "OPEN", contactId: null, contactName: null, createdAt: "2027-06-01T10:00:00Z",
  };

  function owner(contacts: TradeContact[] = [contact()]) {
    const request = vi.fn(async (path: string, init?: RequestInit) => (!init?.method && path === "incidents" ? [incident] : {}));
    render(<IncidentsPanel cabins={[{ id: "cab-1", name: "Cabana 1" }]} contacts={contacts} request={request as never} />);
    return request;
  }

  it("lists incidents with the reporter role and never needs a secret", async () => {
    owner();
    expect(await screen.findByText(/Cabana 1 · Geam spart/)).toBeInTheDocument();
    expect(screen.getByText(/Raportat de personal/)).toBeInTheDocument();
  });

  it("creates an incident for the chosen cabin", async () => {
    const request = owner();
    await screen.findByText(/Geam spart/);
    fireEvent.change(screen.getByLabelText("Cabană"), { target: { value: "cab-1" } });
    fireEvent.change(screen.getByLabelText("Titlu"), { target: { value: "Priza arsă" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează incidentul" }));
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "POST")).toBe(true));
    const post = calls(request).find(([, init]) => init?.method === "POST")!;
    expect(post[0]).toBe("incidents");
    expect(JSON.parse(String(post[1]?.body))).toMatchObject({ cabinId: "cab-1", title: "Priza arsă" });
  });

  it("changes the status and assigns an active contact", async () => {
    const request = owner();
    await screen.findByText(/Geam spart/);
    fireEvent.change(screen.getByLabelText("Stare"), { target: { value: "IN_PROGRESS" } });
    fireEvent.change(screen.getAllByLabelText("Meseriaș")[0]!, { target: { value: "c-1" } });
    fireEvent.click(screen.getAllByRole("button", { name: "Salvează" })[0]!);
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "PATCH")).toBe(true));
    const patch = calls(request).find(([, init]) => init?.method === "PATCH")!;
    expect(patch[0]).toBe("incidents/inc-1");
    expect(JSON.parse(String(patch[1]?.body))).toEqual({ status: "IN_PROGRESS", contactId: "c-1" });
  });

  it("does not offer inactive contacts for a new assignment", async () => {
    owner([contact({ id: "c-2", name: "Fost Meseriaș", active: false })]);
    await screen.findByText(/Geam spart/);
    expect(screen.queryByRole("option", { name: /Fost Meseriaș/ })).toBeNull();
  });
});

describe("staff incident form", () => {
  it("reports for a granted cabin and lists the own reports without contacts", async () => {
    const request = vi.fn(async (path: string, init?: RequestInit) => (init?.method === "POST" ? {}
      : path === "staff/incidents" ? [{ id: "i-1", cabinName: "Cabana 1", title: "Pată", description: null, status: "OPEN", createdAt: "2027-06-01T10:00:00Z" }] : []));
    render(<StaffIncidentForm cabins={[{ id: "cab-1", name: "Cabana 1" }]} request={request as never} />);
    expect(await screen.findByText(/Cabana 1 · Pată/)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Cabană"), { target: { value: "cab-1" } });
    fireEvent.change(screen.getByLabelText("Ce s-a întâmplat"), { target: { value: "Pată pe covor" } });
    fireEvent.click(screen.getByRole("button", { name: "Trimite proprietarului" }));
    await waitFor(() => expect(calls(request).some(([, init]) => init?.method === "POST")).toBe(true));
    const post = calls(request).find(([, init]) => init?.method === "POST")!;
    expect(post[0]).toBe("staff/incidents");
    expect(JSON.parse(String(post[1]?.body))).toMatchObject({ cabinId: "cab-1", title: "Pată pe covor" });
  });

  it("explains when no cabin is available", () => {
    const request = vi.fn(async () => []);
    render(<StaffIncidentForm cabins={[]} request={request as never} />);
    expect(screen.getByText(/Nu ai cabane cu permisiune de curățenie/)).toBeInTheDocument();
  });
});

describe("trade contacts", () => {
  it("creates a contact and refreshes the directory", async () => {
    const request = vi.fn(async () => ({}));
    const onChanged = vi.fn(async () => {});
    render(<TradeContactsPanel contacts={[]} request={request as never} onChanged={onChanged} />);
    fireEvent.change(screen.getByLabelText("Nume"), { target: { value: "Maria" } });
    fireEvent.change(screen.getByLabelText("Meserie"), { target: { value: "Electrician" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează meseriașul" }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    const [path, init] = calls(request)[0]!;
    expect(path).toBe("trade-contacts");
    expect(init?.method).toBe("POST");
    expect(JSON.parse(String(init?.body))).toMatchObject({ name: "Maria", trade: "Electrician" });
  });

  it("deactivates a contact and marks inactive ones", async () => {
    const request = vi.fn(async () => undefined);
    const onChanged = vi.fn(async () => {});
    render(<TradeContactsPanel contacts={[contact(), contact({ id: "c-2", name: "Vechi", active: false })]} request={request as never} onChanged={onChanged} />);
    expect(screen.getByText(/Vechi · Instalator \(inactiv\)/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Dezactivează Vechi" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Dezactivează Ion Instalator" }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    expect(calls(request)[0]).toEqual(["trade-contacts/c-1", { method: "DELETE" }]);
  });

  it("shows the backend error when saving fails", async () => {
    const request = vi.fn(async () => { throw new Error("email invalid"); });
    render(<TradeContactsPanel contacts={[]} request={request as never} onChanged={async () => {}} />);
    fireEvent.change(screen.getByLabelText("Nume"), { target: { value: "Maria" } });
    fireEvent.change(screen.getByLabelText("Meserie"), { target: { value: "Electrician" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează meseriașul" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("email invalid");
  });
});
