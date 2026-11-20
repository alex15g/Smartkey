import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CalendarTimeline } from "@/components/owner/CalendarTimeline";
import { OverviewSection } from "@/components/owner/OverviewSection";
import { OwnerSidebar } from "@/components/owner/OwnerSidebar";
import { Rows } from "@/components/owner/OwnerFormParts";
import { ReservationsSection } from "@/components/owner/ReservationsSection";
import type { Cabin, OwnerContext, Property, Row } from "@/components/owner/owner-shared";
import type { OwnerCalendarReservation } from "@/lib/use-owner-calendar-data";

afterEach(() => cleanup());

const cabins = [{ id: "c1", name: "Cabana Brad", active: true }] as unknown as Cabin[];

describe("sidebar pending badge", () => {
  it("stays out of the accessible name and out of the dom while nothing waits", () => {
    render(<OwnerSidebar active="overview" onSelect={() => undefined} />);
    expect(screen.getByRole("button", { name: "Calendar & rezervări" })).toBeInTheDocument();
    expect(document.querySelector(".owner-sidebar-count")).toBeNull();
  });

  it("marks the reservations item and names the count for a screen reader", () => {
    render(<OwnerSidebar active="overview" onSelect={() => undefined} pendingCount={3} />);
    expect(document.querySelector(".owner-sidebar-count")).toHaveTextContent("3");
    //the badge itself is hidden, the count reaches a screen reader through the spelled-out label
    expect(document.querySelector(".owner-sidebar-count")).toHaveAttribute("aria-hidden", "true");
    expect(screen.getByRole("button", { name: /3 cereri în așteptare/ })).toHaveTextContent("Calendar & rezervări");
    //the other items keep their plain names
    expect(screen.getByRole("button", { name: "Plăți" })).toBeInTheDocument();
  });
});

describe("dashboard structure", () => {
  const counts = { pending: 2, arrivals: 1, departures: 0, checked_in: 4, payments_due: 0, payments_overdue: 0, alerts_24h: 0 };
  const full = { name: "Pensiunea Codru", location: "Brașov", publicVisible: true } as unknown as Property;

  it("keeps every figure readable and splits them into a band and secondary metrics", () => {
    render(<OverviewSection dashboard={{ counts, activeCabins: 1, upcoming: [], cabinStates: [], alerts: [] }}
      property={null} cabins={[]} pricing={{}} setSection={() => undefined} />);
    for (const label of ["Cereri în așteptare", "Sosiri în perioada selectată", "Plecari", "Plăți restante", "Alerte (24 h)"]) {
      expect(screen.getByText(label).closest(".owner-band-figure")).not.toBeNull();
    }
    for (const label of ["Oaspeți cazați", "Cabane active", "Plăți scadente în 7 zile"]) {
      expect(screen.getByText(label).closest(".owner-metric")).not.toBeNull();
    }
  });

  it("drops the setup checklist once every step is done", () => {
    const { rerender } = render(<OverviewSection dashboard={{ counts }} property={full} cabins={cabins} pricing={{}} setSection={() => undefined} />);
    expect(screen.getByRole("heading", { name: "Configurare inițială" })).toBeInTheDocument();
    rerender(<OverviewSection dashboard={{ counts }} property={full} cabins={cabins} pricing={{ nightPrice: "200" }} setSection={() => undefined} />);
    expect(screen.queryByRole("heading", { name: "Configurare inițială" })).toBeNull();
  });
});

describe("stacked tables", () => {
  it("labels each cell so a phone can read the row without the header", () => {
    const { container } = render(<Rows rows={[{ id: "1", guestName: "Ana" }]} empty="gol" fields={["guestName"]} stack />);
    expect(container.firstElementChild).toHaveClass("overflow-x-auto", "owner-rows-stack");
    expect(screen.getByText("Ana")).toHaveAttribute("data-label", "Oaspete");
    expect(container.querySelector("table")?.className).not.toContain("min-w-");
  });

  it("keeps the scrolling table for the wide lists", () => {
    const { container } = render(<Rows rows={[{ id: "1", guestName: "Ana" }]} empty="gol" fields={["guestName"]} />);
    expect(container.firstElementChild).not.toHaveClass("owner-rows-stack");
    expect(container.querySelector("table")?.className).toContain("min-w-[600px]");
  });
});

describe("owner calendar grid", () => {
  //only the Date object is faked, so react and testing-library keep their real timers
  beforeEach(() => { vi.useFakeTimers({ toFake: ["Date"] }); vi.setSystemTime(new Date("2026-11-22T10:00:00Z")); });
  afterEach(() => vi.useRealTimers());

  function stay(overrides: Partial<OwnerCalendarReservation> = {}): OwnerCalendarReservation {
    return {
      id: "r1", cabinId: "c1", guestName: "Ana Pop", guestEmail: "ana@example.test", guestCount: 2,
      checkIn: "2026-11-21T13:00:00Z", checkOut: "2026-11-23T09:00:00Z", status: "CONFIRMED", source: "DIRECT",
      totalPrice: null, currency: null, paymentStatus: "UNPAID", ...overrides,
    };
  }

  function timeline(reservations: OwnerCalendarReservation[] = []) {
    render(<CalendarTimeline cabins={cabins} reservations={reservations} icalEvents={[]} from="2026-11-20"
      timezone="Europe/Bucharest" mode="timeline" />);
    return screen.getByTestId("owner-calendar-table");
  }

  it("marks the current day without changing the column header text", () => {
    const table = timeline();
    const headers = Array.from(table.querySelectorAll("thead th"));
    const todayHeader = headers.find((header) => header.getAttribute("aria-current") === "date");
    expect(todayHeader).toBeDefined();
    //22 november 2026 is the faked day, the header still reads only the date
    expect(todayHeader?.textContent).toBe(new Date("2026-11-22T12:00:00Z").toLocaleDateString("ro-RO", { timeZone: "UTC", weekday: "short", day: "2-digit", month: "2-digit" }));
    expect(headers.filter((header) => header.getAttribute("aria-current") === "date")).toHaveLength(1);
    expect(table.querySelectorAll("tbody .cal-today").length).toBe(1);
  });

  it("tints the weekend columns and keeps one column per day", () => {
    const table = timeline();
    expect(table.querySelectorAll("colgroup col")).toHaveLength(15);
    //the 14 days from friday 20 november 2026 hold four weekend days, and 22 november is the faked today
    expect(table.querySelectorAll("tbody .cal-weekend").length).toBe(3);
    expect(table.querySelectorAll("tbody .cal-today").length).toBe(1);
  });

  it("writes the guest name only where the stay starts", () => {
    timeline([stay()]);
    expect(screen.getAllByText("Ana Pop")).toHaveLength(1);
    //the stay still covers three columns, the later ones are plain bars
    expect(document.querySelectorAll(".cal-seg-continues")).toHaveLength(2);
    expect(document.querySelectorAll(".cal-seg-direct")).toHaveLength(3);
  });

  it("leaves a free day empty instead of printing a filler character", () => {
    timeline();
    expect(screen.queryByText("·")).toBeNull();
  });
});

describe("reservation list controls", () => {
  function context() {
    const setFrom = vi.fn();
    const setTo = vi.fn();
    const ctx = {
      accessToken: "token", request: vi.fn(async () => []), cabins, property: { timezone: "Europe/Bucharest" } as unknown as Property,
      selectedCabin: "c1", from: "2026-11-20", to: "2026-12-20", setFrom, setTo, setError: vi.fn(), setNotice: vi.fn(),
      run: vi.fn(), act: vi.fn(), selectedRangeQuery: vi.fn(() => "from=a&to=b"), load: vi.fn(),
      refreshReservations: vi.fn(), refreshOverview: vi.fn(),
    } as unknown as OwnerContext;
    render(<ReservationsSection ctx={ctx} reservations={[]} calendarIcalEvents={[]} boxes={[]} messages={[] as Row[]}
      stayRequests={[]} loadStayRequests={vi.fn()} />);
    return { setFrom, setTo };
  }

  it("names the statuses and the sources in words instead of api codes", () => {
    context();
    const statuses = screen.getByLabelText("Stare") as HTMLSelectElement;
    expect(Array.from(statuses.options).map((option) => option.text)).toContain("În așteptare");
    expect(Array.from(statuses.options).map((option) => option.text)).not.toContain("PENDING");
    const sources = screen.getByLabelText("Sursă") as HTMLSelectElement;
    expect(Array.from(sources.options).map((option) => option.text)).toEqual(["Toate sursele", "Online", "Manuală", "iCal / Airbnb"]);
  });

  it("shows a filter as unset instead of asking the owner to choose", () => {
    context();
    //an empty filter means every row, so it must not be required and not fall back to the placeholder
    const statuses = screen.getByLabelText("Stare") as HTMLSelectElement;
    expect(statuses.required).toBe(false);
    expect(statuses.selectedOptions[0].text).toBe("Toate stările");
    //"Cabană" also labels the manual, block and hold forms, so the filter is picked by its own id
    expect(document.getElementById("reservationCabinFilter")?.querySelector("option[disabled]")).toBeNull();
    //the forms that really need a choice keep their placeholder
    expect(document.getElementById("cabinId")?.querySelector("option[disabled]")).not.toBeNull();
  });

  it("moves the loaded range by the width of the timeline and back to today", () => {
    const { setFrom, setTo } = context();
    fireEvent.click(screen.getByRole("button", { name: "Perioada următoare" }));
    expect(setFrom).toHaveBeenCalledWith("2026-12-04");
    expect(setTo).toHaveBeenCalledWith("2027-01-03");

    fireEvent.click(screen.getByRole("button", { name: "Perioada anterioară" }));
    expect(setFrom).toHaveBeenCalledWith("2026-11-06");
    expect(setTo).toHaveBeenCalledWith("2026-12-06");

    fireEvent.click(screen.getByRole("button", { name: "Azi" }));
    expect(setFrom).toHaveBeenCalledTimes(3);
  });

  it("separates the calendar from the list so the filters belong to the list", () => {
    context();
    expect(screen.getByRole("heading", { name: "Calendar și listă" })).toBeInTheDocument();
    const list = screen.getByRole("heading", { name: "Lista rezervărilor" }).closest("article");
    expect(list).not.toBeNull();
    expect(list?.contains(screen.getByLabelText("Stare"))).toBe(true);
    expect(list?.querySelector("[data-testid=owner-calendar-table]")).toBeNull();
  });
});
