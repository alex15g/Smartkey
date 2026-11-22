import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccessCodePanel } from "@/components/owner/AccessCodePanel";
import { CabinForm } from "@/components/owner/CabinForms";
import { CalendarTimeline } from "@/components/owner/CalendarTimeline";
import { ChecklistTemplateEditor } from "@/components/owner/ChecklistTemplateEditor";
import { CleaningTaskCard } from "@/components/owner/CleaningTaskCard";
import { CouponsPanel } from "@/components/owner/CouponsPanel";
import { doorStateLabel, firmwareLabel, keyStateLabel, modeLabel, ReservationDeviceState } from "@/components/owner/DeviceStateBadges";
import { ExtrasPanel } from "@/components/owner/ExtrasPanel";
import { FaqPanel } from "@/components/owner/FaqPanel";
import { HouseGuidePanel } from "@/components/owner/HouseGuidePanel";
import { IcalEventsPanel, icalErrorText } from "@/components/owner/IcalEventsPanel";
import { IncidentsPanel } from "@/components/owner/IncidentsPanel";
import { KeyBoxPanel, type KeyBox } from "@/components/owner/KeyBoxPanel";
import { MessageTemplatesPanel, templateErrorText, type MessageTemplate } from "@/components/owner/MessageTemplatesPanel";
import { OverviewSection } from "@/components/owner/OverviewSection";
import { PaymentPanel } from "@/components/owner/PaymentPanel";
import { PropertyProfileForm, type OwnerProperty } from "@/components/owner/PropertyProfileForm";
import { RecurringTasksPanel } from "@/components/owner/RecurringTasksPanel";
import { actionLabel } from "@/components/owner/ReservationHistoryPanel";
import { priceErrorMessage } from "@/components/owner/ReservationPricePanel";
import { SecurityDepositPanel } from "@/components/owner/SecurityDepositPanel";
import { StayTimeRequestsPanel, stayTimeDecisionError } from "@/components/owner/StayTimeRequestsPanel";
import { TradeContactsPanel } from "@/components/owner/TradeContactsPanel";
import { formatCalendarDate, formatInstantInTimezone } from "@/lib/calendar-dates";
import { LocaleProvider } from "@/lib/i18n/context";

vi.mock("next/link", () => ({ default: ({ href, children, ...props }: React.AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) => <a href={href} {...props}>{children}</a> }));

const en = (node: React.ReactNode) => <LocaleProvider locale="en">{node}</LocaleProvider>;
const cabins = [{ id: "c1", name: "Cabana Stejar" }];
const emptyRequest = () => vi.fn(async () => []) as never;

beforeEach(() => { vi.spyOn(window, "confirm").mockReturnValue(false); });
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("owner panels in english", () => {
  it("translates the overview cards, the setup list and the due payments", () => {
    const dashboard = {
      counts: { pending: 2, arrivals: 3, checked_in: 1, departures: 0, payments_due: 1, payments_overdue: 1, alerts_24h: 0 },
      activeCabins: 1, upcoming: [], cabinStates: [], alerts: [],
      paymentsDue: [{ reservationId: "r1", kind: "DEPOSIT", guestName: "Ana", cabinName: "Stejar", dueAt: "2026-11-20T10:00:00Z", overdue: true }],
    };
    render(en(<OverviewSection dashboard={dashboard} property={null} cabins={[]} pricing={{}} setSection={vi.fn()} />));
    expect(screen.getByText("Pending requests")).toBeInTheDocument();
    expect(screen.getByText("Payments due in 7 days")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Upcoming stays" })).toBeInTheDocument();
    expect(screen.getByText("There are no reservations in the coming period.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Initial setup" })).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "Configure" })).toHaveLength(4);
    expect(screen.getByText("Overdue payment")).toBeInTheDocument();
    expect(screen.getByText(new RegExp(`Deposit · ${new Date("2026-11-20T10:00:00Z").toLocaleDateString("en-GB")}`))).toBeInTheDocument();
    expect(screen.queryByText("Cereri în așteptare")).not.toBeInTheDocument();
  });

  it("translates the simple list panels (extras, coupons, guide, faq, deposits, contacts, incidents, recurring, checklist)", async () => {
    const request = emptyRequest();
    render(en(<>
      <ExtrasPanel cabins={cabins} request={request} />
      <CouponsPanel cabins={cabins} request={request} />
      <HouseGuidePanel cabins={cabins} request={request} />
      <FaqPanel request={request} />
      <SecurityDepositPanel reservations={[]} request={request} />
      <TradeContactsPanel contacts={[]} request={request} onChanged={async () => undefined} />
      <IncidentsPanel cabins={cabins} contacts={[]} request={request} />
      <RecurringTasksPanel cabins={cabins} contacts={[]} currency="EUR" request={request} />
      <ChecklistTemplateEditor cabins={cabins} request={request} />
    </>));
    for (const heading of ["Add an extra", "Add a discount coupon", "Add a section to the house guide", "Add a frequently asked question",
      "Add a damage deposit", "Add a tradesperson", "Report an incident or damage", "Add a recurring task", "Cleaning checklist"]) {
      expect(screen.getByRole("heading", { name: heading })).toBeInTheDocument();
    }
    await waitFor(() => expect(screen.getByText("There are no extras.")).toBeInTheDocument());
    expect(screen.getByText("There are no coupons.")).toBeInTheDocument();
    expect(screen.getByText("There are no published questions.")).toBeInTheDocument();
    expect(screen.getByText("There are no deposits.")).toBeInTheDocument();
    expect(screen.getByText("There are no saved tradespeople.")).toBeInTheDocument();
    expect(screen.getByText("There are no incidents.")).toBeInTheDocument();
    expect(screen.getByText("There are no recurring tasks.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Save the extra" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Salvează extra-ul" })).not.toBeInTheDocument();
  });

  it("shows a translated error when a list cannot be loaded", async () => {
    const request = vi.fn(async () => { throw "boom"; });
    render(en(<ExtrasPanel cabins={cabins} request={request as never} />));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("The extras could not be loaded."));
  });

  it("translates the property form, its validation and the mapped backend errors", async () => {
    const property: OwnerProperty = {
      slug: "casa", name: "Casa", description: "", location: "Brașov", publicEmail: "", publicPhone: "", publicVisible: false,
      checkInTime: "14:30:00", checkOutTime: "11:00:00", timezone: "Asia/Dubai", currency: "EUR", termsVersion: "t1", termsText: "T",
      cancellationPolicyVersion: "c1", cancellationPolicy: "C", guestCancellationEnabled: true, cancellationDeadlineHours: 24,
      paymentMethods: [{ method: "CASH", enabled: true, instructions: "x" }, { method: "BANK_TRANSFER", enabled: false, instructions: "" }, { method: "REVOLUT", enabled: false, instructions: "" }],
    };
    const onSave = vi.fn().mockRejectedValue(new Error("slug is already in use"));
    render(en(<PropertyProfileForm property={property} onSave={onSave} />));
    expect(screen.getByLabelText(/Property name/)).toBeInTheDocument();
    expect(screen.getByLabelText(/Time zone/)).toBeInTheDocument();
    expect(screen.getByRole("option", { name: "Asia/Dubai (existing value)" })).toBeInTheDocument();
    expect(screen.getByRole("option", { name: "14:30 (existing value)" })).toBeInTheDocument();
    expect(screen.getByText("Required field")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Property name/), { target: { value: " " } });
    fireEvent.blur(screen.getByLabelText(/Property name/));
    expect(screen.getByText("This field is required.")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Property name/), { target: { value: "Casa" } });
    fireEvent.click(screen.getByRole("button", { name: "Save the profile" }));
    expect(await screen.findByText("This public address is already in use.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Publishing" })).toBeInTheDocument();
  });

  it("translates the cabin form messages", () => {
    render(en(<CabinForm onSave={vi.fn()} />));
    expect(screen.getByRole("heading", { name: "Add a cabin" })).toBeInTheDocument();
    fireEvent.submit(screen.getByRole("heading", { name: "Add a cabin" }).closest("form")!);
    expect(screen.getByText("This field is required.")).toBeInTheDocument();
    expect(screen.getByText("Enter a whole number of guests greater than 0.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Create the cabin" })).toBeInTheDocument();
  });

  it("translates the cleaning task card", () => {
    const task = { id: "t1", cabinId: "c1", cabinName: "Stejar", guestName: "Ana", status: "TO_CLEAN", scheduledAt: "2026-11-20T10:00:00Z" };
    render(en(<CleaningTaskCard task={task} request={vi.fn()} onChanged={async () => undefined} onError={vi.fn()} />));
    expect(screen.getByRole("button", { name: "Staff link" })).toBeInTheDocument();
    expect(screen.getByRole("option", { name: "To clean" })).toBeInTheDocument();
    expect(screen.getByLabelText("Internal note")).toBeInTheDocument();
    expect(screen.getByText(new Date(task.scheduledAt).toLocaleString("en-GB"))).toBeInTheDocument();
  });

  it("translates the key box panel, the remote unlock and the credentials", async () => {
    const box: KeyBox = { id: "b1", deviceId: "box-1", name: "Box", online: true, mode: "DEGRADED", firmwareVersion: "1.2.0", lastSeenAt: null,
      slots: [{ slotNumber: 1, cabinId: "c1", keyState: "WITH_GUEST", doorState: "CLOSED" }] };
    const request = vi.fn(async (path: string) => path.endsWith("mqtt-credentials")
      ? { username: "box-1", status: "ACTIVE", version: 2, issuedAt: null, revokedAt: null, lastError: null } : []) as never;
    render(en(<KeyBoxPanel boxes={[box]} cabins={cabins} request={request} onBoxesChange={vi.fn()} onShowHistory={vi.fn()} />));
    expect(screen.getByRole("heading", { name: "Device status" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Register the box" })).toBeInTheDocument();
    fireEvent.click(screen.getByText("Box"));
    expect(screen.getByText(/Last contact: unknown · Firmware: 1.2.0/)).toBeInTheDocument();
    expect(screen.getByText("Degraded mode (local check)")).toBeInTheDocument();
    expect(screen.getByTestId("slot-1")).toHaveTextContent("Slot 1 · Cabana Stejar · The key is with the guest · The door is closed");
    expect(screen.getByRole("button", { name: "Unlock slot 1 (Cabana Stejar)" })).toBeDisabled();
    expect(await screen.findByTestId("credential-status")).toHaveTextContent("Status: Active · Version 2 · User: box-1");
    expect(screen.getByRole("button", { name: "Rotate the credentials" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Event history" })).toBeInTheDocument();
  });

  it("translates the message templates panel and its error text", () => {
    const template: MessageTemplate = { id: "m1", type: "D4_ACCESS_CODES", subjectTemplate: "S", bodyTemplate: "B", enabled: true, customizable: true };
    render(en(<MessageTemplatesPanel templates={[template]} request={vi.fn()} onTemplatesChange={vi.fn()} />));
    expect(screen.getByRole("heading", { name: "Templates" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "D4 · Access codes" })).toBeInTheDocument();
    expect(screen.getByTestId("template-status-D4_ACCESS_CODES")).toHaveTextContent("Custom · Enabled");
    fireEvent.click(screen.getByRole("button", { name: "Edit" }));
    expect(screen.getByRole("list", { name: "Allowed variables" })).toBeInTheDocument();
    expect(screen.getByText(/Required in the body: \{\{arrivalCode\}\}/)).toBeInTheDocument();
    expect(templateErrorText(Object.assign(new Error("unsupported template variable: foo"), { status: 400 }), "en")).toBe("The variable {{foo}} is not allowed.");
    expect(templateErrorText(Object.assign(new Error("x"), { status: 409 }), "en")).toContain("already exists");
    expect(templateErrorText(new Error("boom"), "en")).toBe("Saving failed.");
  });

  it("translates the payment panel", async () => {
    const reservation = { id: "r1", cabinId: "c1", cabinName: "Stejar", guestName: "Ana", guestEmail: "a@b.c", guestCount: 2, checkIn: "2026-11-20T10:00:00Z",
      checkOut: "2026-11-22T10:00:00Z", status: "CANCELLED", source: "DIRECT", totalPrice: 200, currency: "EUR", paymentStatus: "UNPAID", paymentOverdue: true, depositOverdue: true };
    const request = vi.fn(async (path: string) => path.endsWith("summary")
      ? { netPaid: 50, refundedTotal: 10, cancellationPenaltyAmount: null, suggestedRefund: 5 } : []) as never;
    render(en(<PaymentPanel reservation={reservation} request={request} onChanged={async () => undefined} />));
    expect(screen.getByText("Overdue payment")).toBeInTheDocument();
    expect(screen.getByText("Deposit overdue")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Record the payment" })).toBeInTheDocument();
    expect(screen.getAllByRole("option", { name: "Bank transfer" })).toHaveLength(2);
    expect(screen.getByRole("button", { name: "Save the penalty" })).toBeInTheDocument();
    expect(await screen.findByText(/Net collected: €50\.00 \(refunded €10\.00\) · Suggested refund: €5\.00/)).toBeInTheDocument();
    expect(screen.getByText("No payment recorded.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Download the pro-forma/ })).toBeInTheDocument();
  });

  it("translates the access code panel states", async () => {
    const state = { issued: true, validPair: true, issuedAt: null, arrival: "ACTIVE", departure: "USED", arrivalFrom: null, arrivalUntil: null, departureFrom: null, departureUntil: null };
    render(en(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={vi.fn(async () => state) as never} />));
    expect(await screen.findByTestId("access-code-state")).toHaveTextContent("There is a valid pair of PINs. Arrival: active (— – —). Departure: used (— – —).");
    expect(screen.getByRole("button", { name: "Reissue PINs" })).toBeInTheDocument();
  });

  it("translates the stay time requests", () => {
    const item = { id: "q1", reservationId: "r1", kind: "EARLY_CHECK_IN" as const, status: "PENDING", requestedAt: "2026-11-20T08:00:00Z", originalAt: "2026-11-20T12:00:00Z",
      guestNote: "flight", decisionReason: null, cabinName: "Stejar", guestName: "Ana", checkIn: "2026-11-20T12:00:00Z", checkOut: "2026-11-22T09:00:00Z", neighbourAt: null, conflict: true };
    render(en(<StayTimeRequestsPanel requests={[item]} request={vi.fn()} onChanged={async () => undefined} />));
    expect(screen.getByText(/Earlier check-in · Ana · Stejar/)).toBeInTheDocument();
    expect(screen.getByText(/Current Check-in:/)).toBeInTheDocument();
    expect(screen.getByText("Guest note: flight")).toBeInTheDocument();
    expect(screen.getByRole("alert")).toHaveTextContent("The approval will be refused.");
    expect(screen.getByRole("button", { name: "Approve" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Reject" })).toBeInTheDocument();
  });

  it("translates the calendar timeline legend, the day headers and the iCal list", () => {
    render(en(<CalendarTimeline cabins={cabins} reservations={[]} from="2026-11-20" timezone="Europe/Bucharest" mode="timeline"
      icalEvents={[{ id: "e1", cabinId: "c1", startAt: "2026-11-21T10:00:00Z", endAt: "2026-11-22T10:00:00Z", summary: "Airbnb", conflicted: false }]} />));
    expect(screen.getByLabelText("Calendar legend")).toHaveTextContent("Online reservation");
    expect(screen.getByLabelText("Calendar legend")).toHaveTextContent("Manual reservation");
    expect(screen.getByRole("columnheader", { name: "Cabin" })).toBeInTheDocument();
    expect(screen.getByRole("columnheader", { name: formatCalendarDate("2026-11-20", "en") })).toBeInTheDocument();
    expect(screen.getByLabelText("iCal events")).toHaveTextContent(formatInstantInTimezone("2026-11-21T10:00:00Z", "Europe/Bucharest", "en"));
  });

  it("translates the imported event panel", () => {
    const event = { id: "e1", cabinId: "c1", startAt: "2027-04-10T12:00:00Z", endAt: "2027-04-13T08:00:00Z", summary: "Airbnb", conflicted: true, state: "CONFLICT" as const };
    render(en(<IcalEventsPanel events={[event]} cabins={cabins} request={vi.fn()} onChanged={async () => undefined}
      stayRules={{ timezone: "Europe/Bucharest", checkInTime: "15:00", checkOutTime: "11:00" }} />));
    expect(screen.getByRole("heading", { name: "Conflicts and imported events" })).toBeInTheDocument();
    expect(screen.getByText("1 event needs attention.")).toBeInTheDocument();
    expect(screen.getByTestId("ical-state-e1")).toHaveTextContent("Conflict");
    expect(screen.getByRole("button", { name: "Find matching reservations" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Create a reservation from the event" })).toBeInTheDocument();
  });
});

describe("owner helpers in english", () => {
  it("returns english device labels and keeps romanian as the default", () => {
    expect(keyStateLabel("IN_BOX", "en")).toBe("The key is in the box");
    expect(keyStateLabel(null, "en")).toBe("Key state unknown");
    expect(doorStateLabel("OPEN", "en")).toBe("The door is open");
    expect(modeLabel("DEGRADED", "en")).toBe("Degraded mode (local check)");
    expect(firmwareLabel(" 1.0 ", "en")).toBe("Firmware: 1.0");
    expect(firmwareLabel(undefined, "en")).toBe("Firmware: unknown");
    expect(keyStateLabel("IN_BOX")).toBe("Cheia este în cutie");
    expect(firmwareLabel(null)).toBe("Firmware: necunoscut");
  });

  it("translates the key and door state of a reservation", () => {
    render(en(<ReservationDeviceState online={false} firmwareVersion={null} keyState="WITH_GUEST" doorState="OPEN" />));
    expect(screen.getByRole("heading", { name: "Key and door" })).toBeInTheDocument();
    expect(screen.getByTestId("reservation-device-state")).toHaveTextContent("The key is with the guest · The door is open · Box offline · Firmware: unknown");
  });

  it("translates the api error mappers and keeps romanian by default", () => {
    const status = (code: number, message: string) => Object.assign(new Error(message), { status: code });
    expect(icalErrorText(status(409, "already linked to another reservation"), "en")).toBe("The event is already linked to another reservation.");
    expect(icalErrorText(status(404, "x"), "en")).toBe("The event or the reservation was not found.");
    expect(icalErrorText(status(404, "x"))).toBe("Evenimentul sau rezervarea nu a fost găsită.");
    expect(priceErrorMessage("below the amount already paid", "en")).toBe("The price cannot be lower than the amount already collected.");
    expect(priceErrorMessage("below the amount already paid")).toBe("Prețul nu poate fi mai mic decât suma deja încasată.");
    expect(priceErrorMessage("another message", "en")).toBe("another message");
    expect(stayTimeDecisionError("already booked", "en")).toBe("The requested period overlaps another reservation or block.");
    expect(stayTimeDecisionError("already decided")).toBe("Cererea a fost deja tratată.");
    expect(actionLabel("PAYMENT_RECORDED", "en")).toBe("Payment recorded");
    expect(actionLabel("PAYMENT_RECORDED")).toBe("Plată înregistrată");
    expect(actionLabel("SOMETHING_NEW", "en")).toBe("SOMETHING_NEW");
  });

  it("formats calendar dates in the chosen language", () => {
    expect(formatCalendarDate("2026-11-20")).toBe(new Date("2026-11-20T12:00:00Z").toLocaleDateString("ro-RO", { timeZone: "UTC", weekday: "short", day: "2-digit", month: "2-digit" }));
    expect(formatCalendarDate("2026-11-20", "en")).toBe(new Date("2026-11-20T12:00:00Z").toLocaleDateString("en-GB", { timeZone: "UTC", weekday: "short", day: "2-digit", month: "2-digit" }));
    expect(within(document.body).queryByText("x")).toBeNull();
  });
});
