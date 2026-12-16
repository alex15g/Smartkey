import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { DateHourField } from "@/components/owner/OwnerFormParts";
import { ReservationsSection } from "@/components/owner/ReservationsSection";
import type { Cabin, OwnerContext, Property, Row } from "@/components/owner/owner-shared";

const originalZone = process.env.TZ;
//a zone far from utc, so the sent instants show that the picked hour is read as local time
beforeAll(() => { process.env.TZ = "Europe/Bucharest"; });
afterAll(() => { if (originalZone === undefined) delete process.env.TZ; else process.env.TZ = originalZone; });
afterEach(() => { cleanup(); sessionStorage.clear(); });

function hidden(name: string) {
  return document.querySelector(`input[type=hidden][name=${name}]`) as HTMLInputElement;
}

describe("DateHourField", () => {
  function field() {
    render(<form data-testid="form"><DateHourField id="checkIn" label="Check-in" defaultHour="15:00" /></form>);
    return { date: screen.getByLabelText("Check-in") as HTMLInputElement, hour: screen.getByLabelText("Ora – Check-in") as HTMLSelectElement };
  }

  it("offers only the 24 whole hours and starts at the given hour", () => {
    const { date, hour } = field();
    expect(date.type).toBe("date");
    expect(Array.from(hour.options).map((option) => option.value)).toEqual(Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, "0")}:00`));
    expect(hour).toHaveValue("15:00");
    //no date yet, so nothing is sent and the required date stops the form
    expect(hidden("checkIn").value).toBe("");
    expect(date.required).toBe(true);
  });

  it("sends the date with the picked hour and no minutes", () => {
    const { date, hour } = field();
    fireEvent.change(date, { target: { value: "2027-06-10" } });
    expect(hidden("checkIn").value).toBe("2027-06-10T15:00");
    fireEvent.change(hour, { target: { value: "09:00" } });
    expect(hidden("checkIn").value).toBe("2027-06-10T09:00");
  });

  it("does not take a time typed into the date box", () => {
    const { date } = field();
    fireEvent.change(date, { target: { value: "2027-06-10T14:30" } });
    expect(date.value).toBe("");
    expect(hidden("checkIn").value).toBe("");
  });

  it("goes back to an empty date and the starting hour when the form is reset", async () => {
    const { date, hour } = field();
    fireEvent.change(date, { target: { value: "2027-06-10" } });
    fireEvent.change(hour, { target: { value: "09:00" } });
    (screen.getByTestId("form") as HTMLFormElement).reset();
    await waitFor(() => expect(hour).toHaveValue("15:00"));
    expect(date.value).toBe("");
    expect(hidden("checkIn").value).toBe("");
  });
});

describe("manual reservation and hold forms", () => {
  const cabins = [{ id: "c1", name: "Cabana Brad", active: true }] as unknown as Cabin[];

  function section(property: Partial<Property>) {
    const request = vi.fn(async () => []);
    const ctx = {
      accessToken: "token", request, cabins, property: { timezone: "Europe/Bucharest", ...property } as unknown as Property,
      selectedCabin: "c1", from: "2027-06-01", to: "2027-07-01", setFrom: vi.fn(), setTo: vi.fn(), setError: vi.fn(), setNotice: vi.fn(),
      run: vi.fn(), act: vi.fn(), selectedRangeQuery: vi.fn(() => "from=a&to=b"), load: vi.fn(),
      refreshReservations: vi.fn(), refreshOverview: vi.fn(),
    } as unknown as OwnerContext;
    render(<ReservationsSection ctx={ctx} reservations={[]} calendarIcalEvents={[]} boxes={[]} messages={[] as Row[]}
      stayRequests={[]} loadStayRequests={vi.fn()} />);
    return request;
  }

  function sentBody(request: ReturnType<typeof vi.fn>, path: string) {
    const call = request.mock.calls.find(([called]) => called === path) as unknown as [string, RequestInit] | undefined;
    return JSON.parse(String(call?.[1].body));
  }

  it("starts the manual reservation at the property hours and sends them on the hour", async () => {
    const request = section({ checkInTime: "14:00:00", checkOutTime: "10:00:00" });
    expect(screen.getByLabelText("Ora – Check-in")).toHaveValue("14:00");
    expect(screen.getByLabelText("Ora – Check-out")).toHaveValue("10:00");
    const form = screen.getByLabelText("Check-in").closest("form") as HTMLFormElement;
    fireEvent.change(within(form).getByLabelText("Cabană"), { target: { value: "c1" } });
    fireEvent.change(within(form).getByLabelText("Nume oaspete"), { target: { value: "Ana Pop" } });
    fireEvent.change(within(form).getByLabelText("Email oaspete"), { target: { value: "ana@example.test" } });
    fireEvent.change(within(form).getByLabelText("Număr oaspeți"), { target: { value: "2" } });
    fireEvent.change(screen.getByLabelText("Check-in"), { target: { value: "2027-06-10" } });
    fireEvent.change(screen.getByLabelText("Check-out"), { target: { value: "2027-06-12" } });
    fireEvent.submit(form);
    await waitFor(() => expect(request).toHaveBeenCalledWith("reservations/manual", expect.objectContaining({ method: "POST" })));
    const body = sentBody(request, "reservations/manual");
    //14:00 and 10:00 in Bucharest in june are 11:00 and 07:00 utc
    expect(body.checkIn).toBe("2027-06-10T11:00:00.000Z");
    expect(body.checkOut).toBe("2027-06-12T07:00:00.000Z");
  });

  it("starts the hold at 15:00 and 11:00 when the property has no hours and sends whole hours", async () => {
    const request = section({});
    expect(screen.getByLabelText("Ora – Început")).toHaveValue("15:00");
    expect(screen.getByLabelText("Ora – Sfârșit")).toHaveValue("11:00");
    const start = document.getElementById("holdStartAt") as HTMLInputElement;
    const form = start.closest("form") as HTMLFormElement;
    //the three create forms share the cabinId id, so the select is picked by its name inside the hold form
    fireEvent.change(form.querySelector("select[name=cabinId]") as HTMLSelectElement, { target: { value: "c1" } });
    fireEvent.change(start,{ target: { value: "2027-06-10" } });
    fireEvent.change(document.getElementById("holdEndAt") as HTMLInputElement, { target: { value: "2027-06-12" } });
    fireEvent.change(screen.getByLabelText("Ora – Sfârșit"), { target: { value: "12:00" } });
    fireEvent.submit(form);
    await waitFor(() => expect(request).toHaveBeenCalledWith("calendar/holds", expect.objectContaining({ method: "POST" })));
    const body = sentBody(request, "calendar/holds");
    expect(body.startAt).toBe("2027-06-10T12:00:00.000Z");
    expect(body.endAt).toBe("2027-06-12T09:00:00.000Z");
  });

  it("leaves the block form with its own date and time fields", () => {
    section({});
    expect(document.getElementById("startAt")).toHaveAttribute("type", "datetime-local");
    expect(document.getElementById("endAt")).toHaveAttribute("type", "datetime-local");
  });
});
