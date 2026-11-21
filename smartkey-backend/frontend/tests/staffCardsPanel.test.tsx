import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { StaffCardsPanel, type StaffCard } from "@/components/owner/StaffCardsPanel";
import { LocaleProvider } from "@/lib/i18n/context";
import { en } from "@/lib/i18n/en";
import { ro } from "@/lib/i18n/ro";

const cabins = [{ id: "c1", name: "Cabana Brad" }, { id: "c2", name: "Cabana Fag" }];
//test only value, a made up card uid
const TEST_UID = "9F8E7D6C";

function card(overrides: Partial<StaffCard> = {}): StaffCard {
  return { id: "k1", label: "Maria, curățenie", cabinIds: ["c1"], status: "ACTIVE", createdAt: "2027-06-01T10:00:00Z", revokedAt: null, lastUsedAt: null, ...overrides };
}

class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

type Handlers = Partial<Record<string, (init?: RequestInit) => unknown>>;

//fake owner api keyed by "METHOD path", the list is a variable the handlers can change
function setup(options: { cards?: StaffCard[]; handlers?: Handlers; cabinList?: typeof cabins } = {}) {
  let list = options.cards ?? [];
  const handlers = options.handlers ?? {};
  const request = vi.fn(async (path: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${path}`;
    if (handlers[key]) return handlers[key]!(init);
    if (key === "GET staff-cards") return list;
    throw new Error(`unexpected ${key}`);
  });
  render(<StaffCardsPanel cabins={options.cabinList ?? cabins} request={request as never} />);
  return {
    request,
    setList: (next: StaffCard[]) => { list = next; },
    calls: (key: string) => request.mock.calls.filter(([path, init]) => `${init?.method ?? "GET"} ${path}` === key),
  };
}

function fillForm(uid = TEST_UID, label = "  Maria  ") {
  fireEvent.change(screen.getByLabelText(/Etichetă/), { target: { value: label } });
  fireEvent.change(screen.getByLabelText(/UID-ul cardului/), { target: { value: uid } });
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); localStorage.clear(); sessionStorage.clear(); });

describe("staff cards panel", () => {
  it("shows the empty state, the hint and the registration form", async () => {
    setup();
    expect(await screen.findByText("Nu există carduri RFID înregistrate.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Carduri RFID pentru personal" })).toBeInTheDocument();
    expect(screen.getByText(/UID-ul nu mai poate fi citit după înregistrare/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Înregistrează cardul" })).toBeDisabled();
  });

  it("lists the cards with status, cabins and the last use and never a uid", async () => {
    setup({ cards: [
      card({ lastUsedAt: "2027-06-10T12:00:00Z" }),
      card({ id: "k2", label: "Ion", cabinIds: ["c1", "c2"] }),
      card({ id: "k3", label: "Vechi", status: "REVOKED", revokedAt: "2027-06-11T09:00:00Z", cabinIds: ["gone"] }),
    ] });

    const first = await screen.findByTestId("staff-card-k1");
    expect(first).toHaveTextContent("Maria, curățenie");
    expect(first).toHaveTextContent("Activ");
    expect(first).toHaveTextContent("Cabane: Cabana Brad");
    expect(first).toHaveTextContent("Folosit ultima dată la");
    expect(screen.getByTestId("staff-card-k2")).toHaveTextContent("Cabane: Cabana Brad, Cabana Fag");
    expect(screen.getByTestId("staff-card-k2")).toHaveTextContent("Nefolosit încă");
    const revoked = screen.getByTestId("staff-card-k3");
    expect(revoked).toHaveTextContent("Revocat");
    expect(revoked).toHaveTextContent("Revocat la");
    expect(revoked).toHaveTextContent("cabană ștearsă");
    //a revoked card has no actions
    expect(within(revoked).queryByRole("button")).not.toBeInTheDocument();
  });

  it("shows a load error when the list cannot be read", async () => {
    setup({ handlers: { "GET staff-cards": () => { throw new ApiError("down", 500); } } });
    expect(await screen.findByRole("alert")).toHaveTextContent("Cardurile nu au putut fi încărcate.");
  });

  it("refuses an invalid uid and a missing cabin without calling the api", async () => {
    const ctx = setup();
    await screen.findByText("Nu există carduri RFID înregistrate.");
    fillForm("04A1B2");
    fireEvent.click(screen.getByLabelText("Cabana Brad"));
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cardul" }));
    expect(await screen.findByText(/UID invalid/)).toBeInTheDocument();

    fireEvent.click(screen.getByLabelText("Cabana Brad"));
    fillForm(TEST_UID);
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cardul" }));
    expect(await screen.findByText("Alege cel puțin o cabană.")).toBeInTheDocument();
    expect(ctx.calls("POST staff-cards")).toHaveLength(0);
  });

  it("registers a card with a normalized uid, clears the form and reloads the list", async () => {
    const ctx = setup({ handlers: { "POST staff-cards": () => card({ id: "k9" }) } });
    await screen.findByText("Nu există carduri RFID înregistrate.");
    fillForm("9f:8e:7d:6c");
    fireEvent.click(screen.getByLabelText("Cabana Brad"));
    fireEvent.click(screen.getByLabelText("Cabana Fag"));
    ctx.setList([card({ id: "k9", label: "Maria" })]);
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cardul" }));

    expect(await screen.findByTestId("staff-card-k9")).toBeInTheDocument();
    expect(JSON.parse(String(ctx.calls("POST staff-cards")[0][1]?.body))).toEqual({ label: "Maria", uid: TEST_UID, cabinIds: ["c1", "c2"] });
    expect(screen.getByRole("status")).toHaveTextContent("UID-ul nu mai poate fi citit");
    expect(screen.getByLabelText(/UID-ul cardului/)).toHaveValue("");
    expect(screen.getByLabelText(/Etichetă/)).toHaveValue("");
    expect(screen.getByLabelText("Cabana Brad")).not.toBeChecked();
    //nothing keeps the uid: not the page, not the storage
    expect(document.body).not.toHaveTextContent(TEST_UID);
    expect(JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie])).not.toContain(TEST_UID);
  });

  it("does not allow registering without a cabin to choose", async () => {
    setup({ cabinList: [] });
    expect(await screen.findByText("Nu există cabane. Creează mai întâi o cabană.")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Etichetă/), { target: { value: "Maria" } });
    expect(screen.getByRole("button", { name: "Înregistrează cardul" })).toBeDisabled();
  });

  it.each([
    [409, "este deja înregistrat"],
    [404, "Una dintre cabane nu a fost găsită"],
    [400, "Date invalide"],
    [500, "Cardul nu a putut fi înregistrat"],
  ])("maps register status %i to a romanian message", async (status, text) => {
    setup({ handlers: { "POST staff-cards": () => { throw new ApiError("refused", status); } } });
    await screen.findByText("Nu există carduri RFID înregistrate.");
    fillForm();
    fireEvent.click(screen.getByLabelText("Cabana Brad"));
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cardul" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(text);
  });

  it("edits the label and the cabins of a live card", async () => {
    const ctx = setup({ cards: [card()], handlers: { "PATCH staff-cards/k1": () => card() } });
    fireEvent.click(await screen.findByRole("button", { name: "Modifică cardul Maria, curățenie" }));
    fireEvent.change(screen.getByLabelText(/Etichetă/, { selector: "#staff-card-edit-label-k1" }), { target: { value: " Maria nou " } });
    fireEvent.click(screen.getByLabelText("Cabana Fag", { selector: "#staff-card-edit-k1-c2" }));
    ctx.setList([card({ label: "Maria nou", cabinIds: ["c1", "c2"] })]);
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));

    await waitFor(() => expect(ctx.calls("PATCH staff-cards/k1")).toHaveLength(1));
    expect(JSON.parse(String(ctx.calls("PATCH staff-cards/k1")[0][1]?.body))).toEqual({ label: "Maria nou", cabinIds: ["c1", "c2"] });
    expect(await screen.findByText("Cardul a fost actualizat.")).toBeInTheDocument();
    expect(await screen.findByText(/Cabane: Cabana Brad, Cabana Fag/)).toBeInTheDocument();
  });

  it("maps an edit of a revoked card to a romanian message and cancel closes the editor", async () => {
    setup({ cards: [card()], handlers: { "PATCH staff-cards/k1": () => { throw new ApiError("revoked", 409); } } });
    fireEvent.click(await screen.findByRole("button", { name: "Modifică cardul Maria, curățenie" }));
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Cardul este revocat");

    fireEvent.click(screen.getByRole("button", { name: "Renunță" }));
    expect(screen.queryByRole("button", { name: "Salvează" })).not.toBeInTheDocument();
  });

  it("asks for a confirmation before revoking and revokes only after it", async () => {
    const ctx = setup({ cards: [card()], handlers: { "DELETE staff-cards/k1": () => undefined } });
    fireEvent.click(await screen.findByRole("button", { name: "Revocă cardul" }));
    const dialog = screen.getByRole("alertdialog", { name: "Confirmă revocarea cardului" });
    expect(dialog).toHaveTextContent("refuzat imediat");
    expect(ctx.calls("DELETE staff-cards/k1")).toHaveLength(0);

    ctx.setList([card({ status: "REVOKED", revokedAt: "2027-06-11T09:00:00Z" })]);
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirmă revocarea cardului" }));

    await waitFor(() => expect(ctx.calls("DELETE staff-cards/k1")).toHaveLength(1));
    expect(await within(await screen.findByTestId("staff-card-k1")).findByText("Revocat")).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Cardul a fost revocat.");
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
  });

  it("discarding the revoke dialog changes nothing and a failed revoke is reported", async () => {
    const ctx = setup({ cards: [card()], handlers: { "DELETE staff-cards/k1": () => { throw new ApiError("down", 500); } } });
    fireEvent.click(await screen.findByRole("button", { name: "Revocă cardul" }));
    fireEvent.click(screen.getByRole("button", { name: "Renunță" }));
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(ctx.calls("DELETE staff-cards/k1")).toHaveLength(0);

    fireEvent.click(screen.getByRole("button", { name: "Revocă cardul" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirmă revocarea cardului" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Cardul nu a putut fi revocat.");
  });
});

describe("staff cards panel in english", () => {
  it("translates the form, the list and the badges", async () => {
    const request = vi.fn(async () => [card({ lastUsedAt: "2027-06-10T12:00:00Z" }), card({ id: "k2", status: "REVOKED", revokedAt: "2027-06-11T09:00:00Z" })]);
    render(<LocaleProvider locale="en"><StaffCardsPanel cabins={cabins} request={request as never} /></LocaleProvider>);

    expect(await screen.findByRole("heading", { name: "Staff RFID cards" })).toBeInTheDocument();
    expect(screen.getByLabelText(/Card UID/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Register the card" })).toBeInTheDocument();
    const first = screen.getByTestId("staff-card-k1");
    expect(first).toHaveTextContent("Active");
    expect(first).toHaveTextContent("Cabins: Cabana Brad");
    expect(first).toHaveTextContent("Last used at");
    expect(screen.getByTestId("staff-card-k2")).toHaveTextContent("Revoked at");
    expect(screen.getByRole("button", { name: "Revoke the card" })).toBeInTheDocument();
  });

  it("has the same placeholders in both languages for every staff card key", () => {
    const keys = Object.keys(ro).filter((key) => key.startsWith("owner.sc."));
    expect(keys.length).toBeGreaterThan(35);
    const placeholders = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).sort();
    for (const key of keys) {
      expect(placeholders(en[key as keyof typeof en]), key).toEqual(placeholders(ro[key as keyof typeof ro]));
      expect(en[key as keyof typeof en], key).not.toBe("");
    }
  });
});
