import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { IcalEventsPanel, icalErrorText, type IcalImportEvent } from "@/components/owner/IcalEventsPanel";

const cabins = [{ id: "cabin-1", name: "Cabana Lac" }];
const stayRules = { timezone: "Europe/Bucharest", checkInTime: "15:00", checkOutTime: "11:00" };

//all-day airbnb dates arrive as local midnight in the property time zone
function event(overrides: Partial<IcalImportEvent> = {}): IcalImportEvent {
  return {
    id: "event-1", cabinId: "cabin-1", startAt: "2027-04-09T21:00:00Z", endAt: "2027-04-12T21:00:00Z",
    summary: "Reserved", conflicted: false, state: "IMPORTED", linkedReservationId: null, linkedGuestName: null, removedAt: null,
    ...overrides,
  };
}

class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

type Handlers = Partial<Record<string, (init?: RequestInit) => unknown>>;

//fake owner api keyed by "METHOD path"
function setup(events: IcalImportEvent[], handlers: Handlers = {}) {
  const request = vi.fn(async (path: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${path}`;
    if (handlers[key]) return handlers[key]!(init);
    throw new Error(`unexpected ${key}`);
  });
  const onChanged = vi.fn(async () => {});
  render(<IcalEventsPanel events={events} cabins={cabins} stayRules={stayRules} request={request as never} onChanged={onChanged} />);
  return {
    request, onChanged,
    calls: (key: string) => request.mock.calls.filter(([path, init]) => `${init?.method ?? "GET"} ${path}` === key),
  };
}

function card() {
  return screen.getByRole("region", { name: "Cabana Lac: 2027-04-10 – 2027-04-13" });
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("ical events panel", () => {
  it("shows romanian state labels and counts what needs attention", () => {
    setup([
      event({ id: "a", state: "CONFLICT", conflicted: true }),
      event({ id: "b", state: "LINKED", linkedReservationId: "r-1", linkedGuestName: "Maria" }),
      event({ id: "c", state: "DATES_CHANGED", linkedReservationId: "r-2", linkedGuestName: "Ion" }),
      event({ id: "d", state: "REMOVED", linkedReservationId: "r-3", removedAt: "2027-04-01T10:00:00Z" }),
      event({ id: "e" }),
    ]);
    expect(screen.getByTestId("ical-state-a")).toHaveTextContent("Conflict");
    expect(screen.getByTestId("ical-state-b")).toHaveTextContent("Legat de rezervare");
    expect(screen.getByTestId("ical-state-c")).toHaveTextContent("Date modificate");
    expect(screen.getByTestId("ical-state-d")).toHaveTextContent("Eliminat din calendarul extern");
    expect(screen.getByTestId("ical-state-e")).toHaveTextContent("Importat");
    expect(screen.getByText("3 evenimente necesită atenție.")).toBeInTheDocument();
    expect(screen.getAllByText(/Legat de rezervarea lui/)[0]).toHaveTextContent("Maria");
  });

  it("shows the empty state", () => {
    setup([]);
    expect(screen.getByText("Nu există evenimente importate în interval.")).toBeInTheDocument();
  });

  it("suggests matching reservations and links only after the owner clicks", async () => {
    const { calls, onChanged } = setup([event({ state: "CONFLICT", conflicted: true })], {
      "GET ical/events/event-1/candidates": () => [
        { reservationId: "r-1", guestName: "Maria", checkIn: "2027-04-10T12:00:00Z", checkOut: "2027-04-13T08:00:00Z",
          status: "CONFIRMED", source: "MANUAL", exactMatch: true },
      ],
      "POST ical/events/event-1/link": () => event({ state: "LINKED" }),
    });
    fireEvent.click(within(card()).getByRole("button", { name: "Caută rezervări potrivite" }));
    const list = await screen.findByRole("list", { name: "Rezervări potrivite" });
    expect(list).toHaveTextContent("Maria · 2027-04-10 – 2027-04-13 · potrivire exactă");
    expect(calls("POST ical/events/event-1/link")).toHaveLength(0);

    fireEvent.click(within(list).getByRole("button", { name: "Leagă" }));
    await waitFor(() => expect(calls("POST ical/events/event-1/link")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST ical/events/event-1/link")[0][1]?.body))).toEqual({ reservationId: "r-1" });
    expect(onChanged).toHaveBeenCalled();
  });

  it("tells the owner when no reservation overlaps", async () => {
    setup([event()], { "GET ical/events/event-1/candidates": () => [] });
    fireEvent.click(within(card()).getByRole("button", { name: "Caută rezervări potrivite" }));
    expect(await screen.findByText(/Nu există rezervări active care se suprapun/)).toBeInTheDocument();
  });

  it("unlinks a linked event", async () => {
    const { calls } = setup([event({ state: "LINKED", linkedReservationId: "r-1", linkedGuestName: "Maria" })], {
      "DELETE ical/events/event-1/link": () => undefined,
    });
    expect(within(card()).queryByRole("button", { name: "Caută rezervări potrivite" })).not.toBeInTheDocument();
    fireEvent.click(within(card()).getByRole("button", { name: "Dezleagă" }));
    await waitFor(() => expect(calls("DELETE ical/events/event-1/link")).toHaveLength(1));
  });

  it("confirms new dates by linking the same reservation again", async () => {
    const { calls } = setup([event({ state: "DATES_CHANGED", linkedReservationId: "r-7", linkedGuestName: "Ion" })], {
      "POST ical/events/event-1/link": () => event({ state: "LINKED" }),
    });
    expect(within(card()).getByText(/Rezervarea nu a fost modificată/)).toBeInTheDocument();
    fireEvent.click(within(card()).getByRole("button", { name: "Confirmă noile date" }));
    await waitFor(() => expect(calls("POST ical/events/event-1/link")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST ical/events/event-1/link")[0][1]?.body))).toEqual({ reservationId: "r-7" });
  });

  it("offers no link or claim for a removed event", () => {
    setup([event({ state: "REMOVED", linkedReservationId: "r-1", removedAt: "2027-04-01T10:00:00Z" })]);
    expect(within(card()).queryByRole("button", { name: "Caută rezervări potrivite" })).not.toBeInTheDocument();
    expect(within(card()).queryByRole("button", { name: "Creează rezervare din eveniment" })).not.toBeInTheDocument();
    expect(within(card()).getByRole("button", { name: "Dezleagă" })).toBeInTheDocument();
  });

  it("creates a reservation that claims the event with the property check-in and check-out times", async () => {
    const { calls, onChanged } = setup([event()], {
      "POST ical/events/event-1/reservation": () => ({ id: "r-new" }),
    });
    fireEvent.click(within(card()).getByRole("button", { name: "Creează rezervare din eveniment" }));
    expect(screen.getByLabelText("Check-in")).toHaveValue("2027-04-10");
    expect(screen.getByLabelText("Check-out")).toHaveValue("2027-04-13");
    fireEvent.change(screen.getByLabelText("Nume oaspete"), { target: { value: "Maria Airbnb" } });
    fireEvent.change(screen.getByLabelText("Email oaspete"), { target: { value: "maria@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Creează rezervarea" }));

    await waitFor(() => expect(calls("POST ical/events/event-1/reservation")).toHaveLength(1));
    expect(JSON.parse(String(calls("POST ical/events/event-1/reservation")[0][1]?.body))).toEqual({
      cabinId: "cabin-1", guestName: "Maria Airbnb", guestEmail: "maria@example.com", guestCount: 2,
      checkIn: "2027-04-10T12:00:00.000Z", checkOut: "2027-04-13T08:00:00.000Z",
    });
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
  });

  it("refuses a claim whose check-out is not after the check-in", () => {
    const { request } = setup([event()]);
    fireEvent.click(within(card()).getByRole("button", { name: "Creează rezervare din eveniment" }));
    fireEvent.change(screen.getByLabelText("Nume oaspete"), { target: { value: "Maria" } });
    fireEvent.change(screen.getByLabelText("Email oaspete"), { target: { value: "maria@example.com" } });
    fireEvent.change(screen.getByLabelText("Check-out"), { target: { value: "2027-04-10" } });
    fireEvent.click(screen.getByRole("button", { name: "Creează rezervarea" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Data de check-out trebuie să fie după data de check-in.");
    expect(request).not.toHaveBeenCalled();
  });

  it("validates the claim form without a request", () => {
    const { request } = setup([event()]);
    fireEvent.click(within(card()).getByRole("button", { name: "Creează rezervare din eveniment" }));
    fireEvent.click(screen.getByRole("button", { name: "Creează rezervarea" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Completează numele și emailul oaspetelui.");
    expect(request).not.toHaveBeenCalled();
  });

  it("shows a romanian error when the link is refused", async () => {
    setup([event()], {
      "GET ical/events/event-1/candidates": () => [
        { reservationId: "r-1", guestName: "Maria", checkIn: "2027-04-10T12:00:00Z", checkOut: "2027-04-13T08:00:00Z",
          status: "CONFIRMED", source: "MANUAL", exactMatch: false },
      ],
      "POST ical/events/event-1/link": () => { throw new ApiError("the reservation is already linked to another imported event", 409); },
    });
    fireEvent.click(within(card()).getByRole("button", { name: "Caută rezervări potrivite" }));
    const list = await screen.findByRole("list", { name: "Rezervări potrivite" });
    expect(list).toHaveTextContent("suprapunere parțială");
    fireEvent.click(within(list).getByRole("button", { name: "Leagă" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Rezervarea este deja legată de alt eveniment importat.");
  });
});

describe("ical error text", () => {
  it.each([
    [404, "iCal event not found", "nu a fost găsită"],
    [409, "the imported event is already linked to another reservation", "deja legat de altă rezervare"],
    [409, "the imported event is already linked to a reservation", "deja legat de o rezervare"],
    [409, "the cabin is already booked in this period", "se suprapune"],
    [422, "too many guests for this cabin", "Prea mulți oaspeți"],
    [422, "the reservation must be in the cabin of the imported event", "aceeași cabană"],
    [422, "the reservation does not overlap the imported event", "nu se suprapune"],
    [422, "only an active reservation can be linked", "rezervare activă"],
    [422, "the imported event is no longer in the external calendar", "nu mai există"],
    [422, "the imported event is not linked", "nu este legat"],
    [400, "invalid request", "nu sunt valide"],
    [500, "boom", "Operațiunea nu a reușit."],
  ])("maps %i %s", (status, detail, expected) => {
    expect(icalErrorText(new ApiError(detail, status))).toContain(expected);
  });
});
