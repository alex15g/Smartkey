import { useState } from "react";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { KeyBoxPanel, type CredentialState, type KeyBox } from "@/components/owner/KeyBoxPanel";

const cabins = [{ id: "c1", name: "Cabana Brad" }, { id: "c2", name: "Cabana Fag" }];
const box: KeyBox = {
  id: "b1", deviceId: "box-1", name: "Cutia principală", online: true, mode: "ONLINE", lastSeenAt: null,
  firmwareVersion: "1.2.0", slots: [{ slotNumber: 1, cabinId: "c1", keyState: "IN_BOX", doorState: "CLOSED" }],
};
const pending: CredentialState = { username: "box-1", status: "PENDING", version: 0, issuedAt: null, revokedAt: null, lastError: null };
const active: CredentialState = { username: "box-1", status: "ACTIVE", version: 2, issuedAt: "2027-06-01T10:00:00Z", revokedAt: null, lastError: null };
const revoked: CredentialState = { username: "box-1", status: "REVOKED", version: 2, issuedAt: "2027-06-01T10:00:00Z", revokedAt: "2027-06-02T10:00:00Z", lastError: null };

class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

type Handlers = Partial<Record<string, (init?: RequestInit) => unknown>>;

//fake owner api keyed by "METHOD path", the list and credential state can be changed by the handlers
function setup(options: { boxes?: KeyBox[]; credential?: CredentialState; handlers?: Handlers } = {}) {
  let credential = options.credential ?? pending;
  let boxes = options.boxes ?? [box];
  const handlers: Handlers = {
    "POST key-boxes/b1/mqtt-credentials": () => { credential = { ...active, version: credential.version + 1 }; return { username: "box-1", password: "Secret-Pass-1", version: credential.version }; },
    "DELETE key-boxes/b1/mqtt-credentials": () => { credential = revoked; return undefined; },
    ...options.handlers,
  };
  const request = vi.fn(async (path: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${path}`;
    if (handlers[key]) {
      const result = await handlers[key]!(init);
      //a registered box appears in the next list answer
      if (key === "POST key-boxes") boxes = [box];
      return result;
    }
    if (key === "GET key-boxes") return boxes;
    if (key === "GET key-boxes/b1/mqtt-credentials") return credential;
    //the backup codes panel has its own test file, here it only needs an empty list
    if (key === "GET key-boxes/b1/backup-codes") return [];
    throw new Error(`unexpected ${key}`);
  });
  function Host() {
    const [list, setList] = useState(boxes);
    return <KeyBoxPanel boxes={list} cabins={cabins} request={request as never}
      onBoxesChange={(next) => { boxes = next; setList(next); }} onShowHistory={vi.fn()} />;
  }
  render(<Host />);
  return { request, calls: (key: string) => request.mock.calls.filter(([path, init]) => `${init?.method ?? "GET"} ${path}` === key) };
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); localStorage.clear(); sessionStorage.clear(); });

describe("key box panel", () => {
  it("shows the empty state and the registration form", () => {
    setup({ boxes: [] });
    expect(screen.getByText(/Nu există cutii de chei/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Înregistrează cutia" })).toBeInTheDocument();
  });

  it("registers a box and refreshes the list", async () => {
    const created = { ...box, id: "b1", mqttCredentials: null };
    const { calls } = setup({ boxes: [], handlers: { "POST key-boxes": () => created } });
    fireEvent.change(screen.getByLabelText(/Device ID/), { target: { value: "box-1" } });
    fireEvent.change(screen.getByLabelText(/Nume cutie/), { target: { value: "Cutia principală" } });
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cutia" }));

    await waitFor(() => expect(calls("POST key-boxes")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST key-boxes")[0][1]?.body))).toEqual({ deviceId: "box-1", name: "Cutia principală" });
    const summary = (await screen.findByText(/Cutia principală/, { selector: "summary" }));
    expect(summary).toHaveTextContent("Online");
    expect(summary.querySelector(".badge-ok")).not.toBeNull();
    expect(screen.queryByTestId("mqtt-password")).not.toBeInTheDocument();
  });

  it("shows the password returned by the registration once", async () => {
    const created = { ...box, mqttCredentials: { username: "box-1", password: "Reg-Pass-9", version: 1 } };
    setup({ boxes: [], credential: active, handlers: { "POST key-boxes": () => created } });
    fireEvent.change(screen.getByLabelText(/Device ID/), { target: { value: "box-1" } });
    fireEvent.change(screen.getByLabelText(/Nume cutie/), { target: { value: "Cutia principală" } });
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cutia" }));

    expect(await screen.findByTestId("mqtt-password")).toHaveTextContent("Reg-Pass-9");
  });

  it("maps a duplicate device id to a romanian message", async () => {
    setup({ boxes: [], handlers: { "POST key-boxes": () => { throw new ApiError("device id already used", 409); } } });
    fireEvent.change(screen.getByLabelText(/Device ID/), { target: { value: "box-1" } });
    fireEvent.change(screen.getByLabelText(/Nume cutie/), { target: { value: "Cutia" } });
    fireEvent.click(screen.getByRole("button", { name: "Înregistrează cutia" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Există deja o cutie cu acest Device ID.");
  });

  it.each([
    [pending, "În așteptare", "Versiune 0"],
    [active, "Activ", "Versiune 2"],
    [{ ...revoked, lastError: "BROKER_DOWN" }, "Revocat", "Ultima eroare: BROKER_DOWN"],
  ])("shows the credential status %#", async (state, label, extra) => {
    setup({ credential: state });
    const status = await screen.findByTestId("credential-status");
    expect(status).toHaveTextContent(`Stare: ${label}`);
    expect(status).toHaveTextContent(extra);
  });

  it("issues the first credentials without a confirmation and hides the password on request", async () => {
    const { calls } = setup();
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Emite credențiale" }));

    expect(await screen.findByTestId("mqtt-password")).toHaveTextContent("Secret-Pass-1");
    expect(screen.getByText(/Parola se afișează o singură dată/)).toBeInTheDocument();
    expect(calls("POST key-boxes/b1/mqtt-credentials")).toHaveLength(1);
    await waitFor(() => expect(screen.getByTestId("credential-status")).toHaveTextContent("Stare: Activ"));

    fireEvent.click(screen.getByRole("button", { name: "Ascunde parola" }));
    expect(screen.queryByTestId("mqtt-password")).not.toBeInTheDocument();
    expect(document.body).not.toHaveTextContent("Secret-Pass-1");
  });

  it("asks for a confirmation before rotating active credentials", async () => {
    const { calls } = setup({ credential: active });
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Rotește credențialele" }));
    expect(screen.getByRole("alertdialog")).toHaveTextContent("Parola veche nu mai funcționează");
    expect(calls("POST key-boxes/b1/mqtt-credentials")).toHaveLength(0);

    fireEvent.click(screen.getByRole("button", { name: "Renunță" }));
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(calls("POST key-boxes/b1/mqtt-credentials")).toHaveLength(0);

    fireEvent.click(screen.getByRole("button", { name: "Rotește credențialele" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirmă rotirea" }));
    expect(await screen.findByTestId("mqtt-password")).toBeInTheDocument();
    expect(calls("POST key-boxes/b1/mqtt-credentials")).toHaveLength(1);
  });

  it("issues again after a revoke without a confirmation", async () => {
    const { calls } = setup({ credential: revoked });
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Emite credențiale" }));
    expect(await screen.findByTestId("mqtt-password")).toBeInTheDocument();
    expect(calls("POST key-boxes/b1/mqtt-credentials")).toHaveLength(1);
  });

  it("asks for a confirmation before revoking and clears the password", async () => {
    const { calls } = setup({ credential: active });
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Rotește credențialele" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirmă rotirea" }));
    await screen.findByTestId("mqtt-password");

    fireEvent.click(screen.getByRole("button", { name: "Revocă credențialele" }));
    expect(screen.getByRole("alertdialog")).toHaveTextContent("brokerul MQTT");
    fireEvent.click(screen.getByRole("button", { name: "Renunță" }));
    expect(calls("DELETE key-boxes/b1/mqtt-credentials")).toHaveLength(0);

    fireEvent.click(screen.getByRole("button", { name: "Revocă credențialele" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirmă revocarea" }));
    await waitFor(() => expect(screen.getByTestId("credential-status")).toHaveTextContent("Stare: Revocat"));
    expect(calls("DELETE key-boxes/b1/mqtt-credentials")).toHaveLength(1);
    expect(screen.queryByTestId("mqtt-password")).not.toBeInTheDocument();
  });

  it("never writes the password to browser storage, cookies or the console", async () => {
    const setItem = vi.spyOn(Storage.prototype, "setItem");
    const log = vi.spyOn(console, "log");
    const error = vi.spyOn(console, "error");
    setup();
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Emite credențiale" }));
    await screen.findByTestId("mqtt-password");

    expect(setItem).not.toHaveBeenCalled();
    expect(log).not.toHaveBeenCalled();
    expect(error).not.toHaveBeenCalled();
    expect(document.cookie).not.toContain("Secret-Pass-1");
  });

  it("copies the password and shows a short feedback", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    setup();
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Emite credențiale" }));
    await screen.findByTestId("mqtt-password");

    fireEvent.click(screen.getByRole("button", { name: "Copiază parola" }));
    expect(await screen.findByText("Copiat")).toBeInTheDocument();
    expect(writeText).toHaveBeenCalledWith("Secret-Pass-1");
  });

  it("shows the broker message on a 503 and no password", async () => {
    setup({ handlers: { "POST key-boxes/b1/mqtt-credentials": () => { throw new ApiError("the mqtt broker did not confirm the change (TIMEOUT), try again", 503); } } });
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Emite credențiale" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Brokerul MQTT nu a confirmat modificarea");
    expect(screen.queryByTestId("mqtt-password")).not.toBeInTheDocument();
  });

  it("disables the issue button while the request is running", async () => {
    let finish: () => void = () => undefined;
    setup({ handlers: { "POST key-boxes/b1/mqtt-credentials": () => new Promise((resolve) => { finish = () => resolve({ username: "box-1", password: "Secret-Pass-1", version: 1 }); }) } });
    await screen.findByTestId("credential-status");
    fireEvent.click(screen.getByRole("button", { name: "Emite credențiale" }));

    await waitFor(() => expect(screen.getByRole("button", { name: "Emite credențiale" })).toBeDisabled());
    finish();
    await screen.findByTestId("mqtt-password");
  });

  it("offers only cabins without a slot and assigns one", async () => {
    const updated = { ...box, slots: [...box.slots, { slotNumber: 2, cabinId: "c2", keyState: null, doorState: null }] };
    const { calls } = setup({ handlers: { "POST key-boxes/b1/slots": () => updated } });
    const form = await screen.findByRole("form", { name: /Atribuie slot/ });
    const options = within(form).getAllByRole("option").map((option) => option.textContent);
    expect(options).toEqual(["Cabana Fag"]);
    expect(within(form).getByLabelText(/Număr slot/)).toHaveValue(2);

    fireEvent.click(within(form).getByRole("button", { name: "Atribuie slotul" }));
    await waitFor(() => expect(screen.getByTestId("slot-2")).toHaveTextContent("Cabana Fag"));
    expect(JSON.parse(String(calls("POST key-boxes/b1/slots")[0][1]?.body))).toEqual({ slotNumber: 2, cabinId: "c2" });
    expect(within(screen.getByRole("form", { name: /Atribuie slot/ })).getByRole("option")).toHaveTextContent("Nicio cabană liberă");
  });

  it("maps slot conflicts to romanian messages", async () => {
    setup({ handlers: { "POST key-boxes/b1/slots": () => { throw new ApiError("the slot is already used", 409); } } });
    const form = await screen.findByRole("form", { name: /Atribuie slot/ });
    fireEvent.click(within(form).getByRole("button", { name: "Atribuie slotul" }));
    expect(await within(form).findByRole("alert")).toHaveTextContent("Slotul este deja folosit.");
  });

  it("unlocks a slot only after a confirmation with a reason", async () => {
    const { calls } = setup({ handlers: { "POST key-boxes/b1/slots/1/unlock": () => ({ id: "cmd-1", status: "PENDING" }) } });
    fireEvent.click(await screen.findByRole("button", { name: /Deblochează slotul 1/ }));
    const dialog = screen.getByRole("alertdialog", { name: "Confirmă deblocarea" });
    expect(calls("POST key-boxes/b1/slots/1/unlock")).toHaveLength(0);
    expect(within(dialog).getByRole("button", { name: "Confirmă deblocarea" })).toBeDisabled();

    fireEvent.change(within(dialog).getByLabelText(/Motiv/), { target: { value: "  oaspetele a pierdut codul  " } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirmă deblocarea" }));

    await waitFor(() => expect(calls("POST key-boxes/b1/slots/1/unlock")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST key-boxes/b1/slots/1/unlock")[0][1]?.body))).toEqual({ reason: "oaspetele a pierdut codul" });
    expect(await screen.findByRole("status")).toHaveTextContent("Comanda de deblocare pentru slotul 1 a fost trimisă");
    expect(screen.queryByRole("alertdialog", { name: "Confirmă deblocarea" })).not.toBeInTheDocument();
  });

  it("sends nothing when the unlock confirmation is cancelled", async () => {
    const { calls } = setup();
    fireEvent.click(await screen.findByRole("button", { name: /Deblochează slotul 1/ }));
    fireEvent.click(within(screen.getByRole("alertdialog", { name: "Confirmă deblocarea" })).getByRole("button", { name: "Renunță" }));

    expect(screen.queryByRole("alertdialog", { name: "Confirmă deblocarea" })).not.toBeInTheDocument();
    expect(calls("POST key-boxes/b1/slots/1/unlock")).toHaveLength(0);
  });

  it("warns when the key is with the guest", async () => {
    const withGuest = { ...box, slots: [{ ...box.slots[0], keyState: "WITH_GUEST" }] };
    setup({ boxes: [withGuest] });
    fireEvent.click(await screen.findByRole("button", { name: /Deblochează slotul 1/ }));

    expect(screen.getByRole("alertdialog", { name: "Confirmă deblocarea" })).toHaveTextContent("cheia este la oaspete");
  });

  it.each([
    [{ ...box, online: false }],
    [{ ...box, mode: "DEGRADED" }],
    [{ ...box, slots: [{ ...box.slots[0], doorState: "OPEN" }] }],
  ])("disables the unlock button when the box state is unsafe %#", async (unsafe) => {
    setup({ boxes: [unsafe] });
    expect(await screen.findByRole("button", { name: /Deblochează slotul 1/ })).toBeDisabled();
  });

  it.each([
    [409, "Deblocarea nu este posibilă acum"],
    [404, "Cutia sau slotul nu a fost găsit"],
    [429, "Prea multe încercări"],
  ])("maps unlock status %i to a romanian message", async (code, text) => {
    setup({ handlers: { "POST key-boxes/b1/slots/1/unlock": () => { throw new ApiError("refused", code); } } });
    fireEvent.click(await screen.findByRole("button", { name: /Deblochează slotul 1/ }));
    const dialog = screen.getByRole("alertdialog", { name: "Confirmă deblocarea" });
    fireEvent.change(within(dialog).getByLabelText(/Motiv/), { target: { value: "motiv valid" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirmă deblocarea" }));

    expect(await within(dialog).findByRole("alert")).toHaveTextContent(text);
  });

  it("keeps the slot lines, firmware and history links of the device state", async () => {
    const showHistory = vi.fn();
    const request = vi.fn(async (path: string) => path.endsWith("backup-codes") ? [] : pending);
    render(<KeyBoxPanel boxes={[box]} cabins={cabins} request={request as never} onBoxesChange={vi.fn()} onShowHistory={showHistory} />);
    expect(screen.getByTestId("slot-1")).toHaveTextContent("Slot 1 · Cabana Brad · Cheia este în cutie · Ușa este închisă");
    expect(screen.getByText(/Firmware: 1.2.0/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Alerte" }));
    expect(showHistory).toHaveBeenCalledWith("b1", "alerts");
    await screen.findByTestId("credential-status");
  });
});
