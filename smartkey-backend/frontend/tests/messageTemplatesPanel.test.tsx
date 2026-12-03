import { useState } from "react";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { messageTypeLabel } from "@/components/owner/message-log";
import { MessageTemplatesPanel, templateErrorText, templateVariables, variablesFor, type MessageTemplate } from "@/components/owner/MessageTemplatesPanel";

const types = [
  "D2_CONFIRMATION", "D2A_REQUEST_RECEIVED", "D3_ARRIVAL_INSTRUCTIONS", "D4_ACCESS_CODES", "D4A_DEPARTURE_PIN", "D5_DEPARTURE_REMINDER",
  "D6_POST_STAY_REVIEW", "D7_CANCELLATION", "D7_RESERVATION_CHANGED", "D7_PAYMENT_REMINDER",
  "D7_STAY_TIME_DECISION",
];

function defaults(): MessageTemplate[] {
  return types.map((type) => ({ id: null, type, subjectTemplate: `Subiect ${type}`, bodyTemplate: `<p>Corp ${type}</p>`, enabled: true, customizable: false }));
}

function custom(type: string, enabled = true): MessageTemplate {
  return { id: `id-${type}`, type, subjectTemplate: "Subiect propriu", bodyTemplate: "<p>Corp propriu</p>", enabled, customizable: true, updatedAt: "2027-06-01T10:00:00Z" };
}

class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

type Handlers = Partial<Record<string, (init?: RequestInit) => unknown>>;

//fake owner api keyed by "METHOD path", the list answer is the current templates
function setup(initial: MessageTemplate[], handlers: Handlers = {}) {
  let current = initial;
  const request = vi.fn(async (path: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${path}`;
    if (handlers[key]) return handlers[key]!(init);
    if (key === "GET message-templates") return current;
    throw new Error(`unexpected ${key}`);
  });
  function Host() {
    const [list, setList] = useState(current);
    return <MessageTemplatesPanel templates={list} request={request as never}
      onTemplatesChange={(next) => { current = next; setList(next); }} />;
  }
  render(<Host />);
  return {
    request,
    setCurrent: (next: MessageTemplate[]) => { current = next; },
    calls: (key: string) => request.mock.calls.filter(([path, init]) => `${init?.method ?? "GET"} ${path}` === key),
  };
}

function card(label: RegExp) {
  return screen.getByRole("region", { name: label });
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("message templates panel", () => {
  it("labels the request received template in romanian", () => {
    setup(defaults());
    expect(card(/^D2A ·/)).toHaveTextContent("Cerere de rezervare primită");
    expect(screen.getByTestId("template-status-D2A_REQUEST_RECEIVED")).toHaveTextContent("Implicit");
  });

  it("lists all template types with subject and state", () => {
    setup([custom("D2_CONFIRMATION", false), ...defaults().slice(1)]);
    expect(screen.getAllByRole("region")).toHaveLength(types.length);
    expect(screen.getByTestId("template-status-D2_CONFIRMATION")).toHaveTextContent("Personalizat · Dezactivat");
    expect(screen.getByTestId("template-status-D3_ARRIVAL_INSTRUCTIONS")).toHaveTextContent("Implicit");
    expect(within(card(/^D2 ·/)).getByText(/Subiect propriu/)).toBeInTheDocument();
    expect(screen.getByText(/se folosește șablonul implicit/)).toBeInTheDocument();
  });

  it("shows every allowed variable while editing", () => {
    setup(defaults());
    fireEvent.click(within(card(/^D4 ·/)).getByRole("button", { name: "Editează" }));
    const list = screen.getByRole("list", { name: "Variabile permise" });
    expect(within(list).getAllByRole("listitem")).toHaveLength(11);
    for (const [name] of templateVariables) expect(within(list).getByText(`{{${name}}}`)).toBeInTheDocument();
    expect(screen.getByText(/Obligatoriu în corp: \{\{arrivalCode\}\}, \{\{departureCode\}\}, \{\{checkInInstructions\}\}/)).toBeInTheDocument();
  });

  it("labels the three D7 templates in romanian", () => {
    setup(defaults());
    expect(card(/Anulare rezervare/)).toBeInTheDocument();
    expect(card(/Modificare rezervare/)).toBeInTheDocument();
    expect(card(/Reminder de plată/)).toBeInTheDocument();
  });

  it("offers the payment variables only where the backend accepts them", () => {
    const names = (type: string) => variablesFor(type).map(([name]) => name);
    expect(names("D2_CONFIRMATION")).toEqual(templateVariables.map(([name]) => name));
    expect(names("D7_CANCELLATION")).not.toContain("reservationLink");
    expect(names("D7_RESERVATION_CHANGED")).toContain("totalPrice");
    expect(names("D7_RESERVATION_CHANGED")).not.toContain("amountDue");
    expect(names("D7_PAYMENT_REMINDER")).toEqual(expect.arrayContaining(["totalPrice", "amountDue", "dueDate"]));

    setup(defaults());
    fireEvent.click(within(card(/Reminder de plată/)).getByRole("button", { name: "Editează" }));
    const list = screen.getByRole("list", { name: "Variabile permise" });
    expect(within(list).getAllByRole("listitem")).toHaveLength(14);
  });

  it("shows the reissued departure pin template with its own variables and the departure code required", () => {
    const names = (type: string) => variablesFor(type).map(([name]) => name);
    expect(names("D4A_DEPARTURE_PIN")).not.toContain("arrivalCode");
    expect(names("D4A_DEPARTURE_PIN")).toEqual(expect.arrayContaining(["departureCode", "departureFrom", "departureUntil", "reservationLink"]));
    expect(names("D4_ACCESS_CODES")).not.toContain("departureFrom");
    expect(messageTypeLabel("D4A_DEPARTURE_PIN", "ro")).toBe("PIN de plecare nou");

    setup(defaults());
    const pin = card(/^D4A ·/);
    expect(pin).toHaveTextContent("PIN de plecare nou");
    fireEvent.click(within(pin).getByRole("button", { name: "Editează" }));
    expect(screen.getByText(/{{departureCode}}/, { selector: "p" })).toBeInTheDocument();
    const list = screen.getByRole("list", { name: "Variabile permise" });
    expect(within(list).queryByText("{{arrivalCode}}")).toBeNull();
    expect(within(list).getByText("{{departureFrom}}")).toBeInTheDocument();
  });

  it("previews the saved text with a post and shows it in a sandboxed frame", async () => {
    const reply = { subject: "Anulat: Cabana Exemplu", bodyHtml: "<p>Salut Maria Example</p>" };
    const { calls } = setup(defaults(), { "POST message-templates/preview": () => reply });
    fireEvent.click(within(card(/Anulare rezervare/)).getByRole("button", { name: "Previzualizează" }));

    expect(await screen.findByText(/Subiect: Anulat: Cabana Exemplu/)).toBeInTheDocument();
    expect(JSON.parse(String(calls("POST message-templates/preview")[0][1]?.body))).toEqual({
      type: "D7_CANCELLATION", subjectTemplate: "Subiect D7_CANCELLATION", bodyTemplate: "<p>Corp D7_CANCELLATION</p>",
    });
    const frame = screen.getByTitle("Corp previzualizare");
    expect(frame).toHaveAttribute("srcdoc", reply.bodyHtml);
    expect(frame.getAttribute("sandbox")).toBe("");
    expect(screen.getByText(/valori de exemplu, nu date reale/)).toBeInTheDocument();
  });

  it("previews unsaved edits without saving anything", async () => {
    const { calls } = setup(defaults(), {
      "POST message-templates/preview": () => ({ subject: "S", bodyHtml: "<p>B</p>" }),
    });
    fireEvent.click(within(card(/^D2 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.change(screen.getByLabelText("Subiect"), { target: { value: "  Draft {{guestName}} " } });
    fireEvent.click(within(screen.getByRole("form")).getByRole("button", { name: "Previzualizează" }));

    await waitFor(() => expect(calls("POST message-templates/preview")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST message-templates/preview")[0][1]?.body))).toMatchObject({
      type: "D2_CONFIRMATION", subjectTemplate: "Draft {{guestName}}",
    });
    expect(calls("POST message-templates")).toHaveLength(0);
    expect(calls("PUT message-templates/id-D2_CONFIRMATION")).toHaveLength(0);
    expect(await screen.findByTitle("Corp previzualizare")).toBeInTheDocument();
  });

  it("shows a romanian error and no preview when the template is invalid", async () => {
    setup(defaults(), {
      "POST message-templates/preview": () => { throw new ApiError("unsupported template variable: amountDue", 400); },
    });
    fireEvent.click(within(card(/^D2 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.click(within(screen.getByRole("form")).getByRole("button", { name: "Previzualizează" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Variabila {{amountDue}} nu este permisă.");
    expect(screen.queryByTitle("Corp previzualizare")).not.toBeInTheDocument();
  });

  it("updates a custom template with put and reloads the list", async () => {
    const saved = { ...custom("D2_CONFIRMATION"), subjectTemplate: "Salut {{guestName}}", updatedAt: "2027-06-02T10:00:00Z" };
    const { calls, setCurrent } = setup([custom("D2_CONFIRMATION"), ...defaults().slice(1)], {
      "PUT message-templates/id-D2_CONFIRMATION": () => { setCurrent([saved, ...defaults().slice(1)]); return saved; },
    });
    fireEvent.click(within(card(/^D2 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.change(screen.getByLabelText("Subiect"), { target: { value: "Salut {{guestName}}" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));

    await waitFor(() => expect(calls("PUT message-templates/id-D2_CONFIRMATION")).toHaveLength(1));
    expect(JSON.parse(String(calls("PUT message-templates/id-D2_CONFIRMATION")[0][1]?.body))).toEqual({
      type: "D2_CONFIRMATION", subjectTemplate: "Salut {{guestName}}", bodyTemplate: "<p>Corp propriu</p>",
    });
    expect(await screen.findByText(/Subiect: Salut \{\{guestName\}\}/)).toBeInTheDocument();
    expect(screen.queryByRole("form")).not.toBeInTheDocument();
  });

  it("creates a custom template from a default with post", async () => {
    const created = custom("D3_ARRIVAL_INSTRUCTIONS");
    const { calls, setCurrent } = setup(defaults(), {
      "POST message-templates": () => { setCurrent([defaults()[0], defaults()[1], created, ...defaults().slice(3)]); return created; },
    });
    fireEvent.click(within(card(/^D3 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.change(screen.getByLabelText("Corp mesaj"), { target: { value: "<p>{{checkInInstructions}}</p>" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));

    await waitFor(() => expect(calls("POST message-templates")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST message-templates")[0][1]?.body))).toMatchObject({
      type: "D3_ARRIVAL_INSTRUCTIONS", bodyTemplate: "<p>{{checkInInstructions}}</p>",
    });
    await waitFor(() => expect(screen.getByTestId("template-status-D3_ARRIVAL_INSTRUCTIONS")).toHaveTextContent("Personalizat"));
  });

  it("toggles a custom template with patch", async () => {
    const disabled = custom("D2_CONFIRMATION", false);
    const { calls, setCurrent } = setup([custom("D2_CONFIRMATION"), ...defaults().slice(1)], {
      "PATCH message-templates/id-D2_CONFIRMATION/enabled": () => { setCurrent([disabled, ...defaults().slice(1)]); return disabled; },
    });
    fireEvent.click(within(card(/^D2 ·/)).getByRole("button", { name: "Dezactivează" }));

    await waitFor(() => expect(calls("PATCH message-templates/id-D2_CONFIRMATION/enabled")).toHaveLength(1));
    expect(JSON.parse(String(calls("PATCH message-templates/id-D2_CONFIRMATION/enabled")[0][1]?.body))).toEqual({ enabled: false });
    expect(await screen.findByText(/la trimitere se folosește șablonul implicit/)).toBeInTheDocument();
  });

  it("does not offer a toggle for a default template", () => {
    setup(defaults());
    const d2 = card(/^D2 ·/);
    expect(within(d2).queryByRole("button", { name: /Dezactivează|Activează/ })).not.toBeInTheDocument();
    expect(within(d2).getByText(/Salvează o dată o variantă proprie/)).toBeInTheDocument();
  });

  it("blocks an empty subject and an empty body without a request", () => {
    const { request } = setup(defaults());
    fireEvent.click(within(card(/^D2 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.change(screen.getByLabelText("Subiect"), { target: { value: "  " } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Subiectul nu poate fi gol.");

    fireEvent.change(screen.getByLabelText("Subiect"), { target: { value: "Ok" } });
    fireEvent.change(screen.getByLabelText("Corp mesaj"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Corpul mesajului nu poate fi gol.");
    expect(request).not.toHaveBeenCalled();
  });

  it("shows a romanian message for a disallowed variable and keeps the form open", async () => {
    setup(defaults(), {
      "POST message-templates": () => { throw new ApiError("unsupported template variable: secret", 400); },
    });
    fireEvent.click(within(card(/^D2 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.change(screen.getByLabelText("Corp mesaj"), { target: { value: "<p>{{secret}}</p>" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Variabila {{secret}} nu este permisă.");
    expect(screen.getByLabelText("Corp mesaj")).toHaveValue("<p>{{secret}}</p>");
  });

  it("shows a romanian message when a required variable is missing", async () => {
    setup(defaults(), {
      "POST message-templates": () => { throw new ApiError("D4 template must include both access codes and arrival instructions", 400); },
    });
    fireEvent.click(within(card(/^D4 ·/)).getByRole("button", { name: "Editează" }));
    fireEvent.click(screen.getByRole("button", { name: "Salvează" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("variabilele obligatorii");
  });
});

describe("template error text", () => {
  it.each([
    [400, "malformed template variable", "scrisă incorect"],
    [400, "subject template is invalid", "Subiectul este gol"],
    [400, "body template is invalid", "Corpul mesajului"],
    [400, "unsupported HTML element in template", "etichetă HTML nepermisă"],
    [400, "HTML attributes are not allowed in message templates", "Atributele HTML"],
    [400, "only the reservation link is allowed on anchors", "reservationLink"],
    [400, "unbalanced HTML in message template", "neînchis"],
    [400, "something else", "nu sunt valide"],
    [409, "a template for this message type already exists", "Există deja"],
    [404, "message template not found", "nu a fost găsit"],
    [500, "boom", "Salvarea nu a reușit."],
  ])("maps %i %s", (status, detail, expected) => {
    expect(templateErrorText(new ApiError(detail, status))).toContain(expected);
  });

  it("never echoes the raw backend text or a template body", () => {
    expect(templateErrorText(new ApiError("boom <p>secret body</p>", 500))).toBe("Salvarea nu a reușit.");
  });
});
