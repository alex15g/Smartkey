"use client";

import { useLocale, useT } from "../../lib/i18n/context";
import { statusLabel } from "../../lib/status";
import { addCalendarDays, calendarRangeInstants, dateInTimezone, formatCalendarDate, formatInstantInTimezone } from "../../lib/calendar-dates";
import { CalendarCabin, OwnerCalendarReservation, OwnerIcalEvent } from "../../lib/use-owner-calendar-data";

const CABIN_COLUMN_REM = 9;

//an unusable time zone must not take the calendar down with it
function todayIn(timezone: string) {
  try {
    return dateInTimezone(new Date().toISOString(), timezone);
  } catch {
    return dateInTimezone(new Date().toISOString(), "UTC");
  }
}

function isWeekend(day: string) {
  const weekday = new Date(`${day}T12:00:00Z`).getUTCDay();
  return weekday === 0 || weekday === 6;
}

export function CalendarTimeline({ cabins, reservations, icalEvents, from, timezone, mode = "timeline" }: {
  cabins: CalendarCabin[];
  reservations: OwnerCalendarReservation[];
  icalEvents: OwnerIcalEvent[];
  from: string;
  timezone: string;
  mode?: "month" | "timeline";
}) {
  const t = useT();
  const locale = useLocale();
  const firstDay = mode === "month" ? `${from.slice(0, 7)}-01` : from;
  const dayCount = mode === "month"
    ? new Date(Date.UTC(Number(firstDay.slice(0, 4)), Number(firstDay.slice(5, 7)), 0)).getUTCDate()
    : 14;
  const days = Array.from({ length: dayCount }, (_, index) => addCalendarDays(firstDay, index));
  const dayColumnRem = mode === "month" ? 4.5 : 6;
  const today = todayIn(timezone);

  //the tint of a cell comes from the day, the colour of a stay from its source and status
  function dayClass(day: string) {
    if (day === today) return " cal-today";
    return isWeekend(day) ? " cal-weekend" : "";
  }

  return <div className="mt-4 overflow-x-auto">
    <div className="mb-2 flex flex-wrap gap-x-5 gap-y-2 text-xs" aria-label={t("owner.tl.legend")}>
      <span className="cal-key" style={{ "--key-colour": "var(--src-direct-bg)" } as React.CSSProperties}>{t("owner.tl.online")}</span>
      <span className="cal-key" style={{ "--key-colour": "var(--src-manual-bg)" } as React.CSSProperties}>{t("owner.tl.manual")}</span>
      <span className="cal-key" style={{ "--key-colour": "var(--src-ical-bg)" } as React.CSSProperties}>{t("owner.tl.ical")}</span>
      <span className="cal-key" style={{ "--key-colour": "var(--src-pending-bg)" } as React.CSSProperties}>{t("owner.tl.pending")}</span>
    </div>
    {/*fixed column widths in rem keep the cells the same size at any zoom or viewport, the container scrolls sideways*/}
    <table className="table-fixed border-collapse text-center text-xs" data-testid="owner-calendar-table"
      style={{ width: `calc(${CABIN_COLUMN_REM}rem + ${dayCount} * ${dayColumnRem}rem)` }}>
      <colgroup><col style={{ width: `${CABIN_COLUMN_REM}rem` }} />
        {days.map((day) => <col key={day} style={{ width: `${dayColumnRem}rem` }} />)}
      </colgroup>
      <thead><tr><th scope="col" className="sticky left-0 z-10 bg-white p-2 text-left">{t("owner.c.cabin")}</th>
        {days.map((day) => <th key={day} scope="col" aria-current={day === today ? "date" : undefined}
          title={day === today ? t("owner.tl.todayColumn") : undefined}
          className={`whitespace-nowrap border-b p-2${dayClass(day)}${day === today ? " cal-head-today" : ""}`}>{formatCalendarDate(day, locale)}</th>)}
      </tr></thead>
      <tbody>{cabins.map((cabin) => <tr key={cabin.id}>
        <th scope="row" className="sticky left-0 z-10 truncate border-b bg-white p-2 text-left" title={cabin.name}>{cabin.name}</th>
        {days.map((day) => {
          const bounds = calendarRangeInstants(day, day, timezone);
          if (!bounds) return <td key={day} className={`h-12 border-b p-1${dayClass(day)}`} />;
          const dayStart = Date.parse(bounds.from);
          const dayEnd = Date.parse(bounds.to);
          const dayReservations = reservations.filter((reservation) => reservation.cabinId === cabin.id
            && Date.parse(reservation.checkIn) < dayEnd && Date.parse(reservation.checkOut) > dayStart);
          const dayEvents = icalEvents.filter((event) => event.cabinId === cabin.id
            && Date.parse(event.startAt) < dayEnd && Date.parse(event.endAt) > dayStart);
          return <td key={day} className={`h-12 overflow-hidden border-b p-1 align-top${dayClass(day)}`}>
            <div className="grid gap-1">
              {dayEvents.map((event) => {
                //the label is written once, where the stay starts, so a long stay reads as one bar
                const starts = dateInTimezone(event.startAt, timezone) === day || day === days[0];
                return <span key={event.id} data-testid={`ical-event-${event.id}`} title={`iCal · ${event.summary}`}
                  className={`cal-seg cal-seg-ical${starts ? "" : " cal-seg-continues"}`}>
                  {starts ? `iCal${mode === "timeline" ? ` · ${event.summary}` : ""}` : " "}
                </span>;
              })}
              {dayReservations.map((reservation) => {
                const tone = reservation.status === "PENDING" ? "cal-seg-pending"
                  : reservation.source === "AIRBNB_ICAL" ? "cal-seg-ical"
                    : reservation.source === "MANUAL" ? "cal-seg-manual" : "cal-seg-direct";
                const starts = dateInTimezone(reservation.checkIn, timezone) === day || day === days[0];
                return <span key={reservation.id} title={`${reservation.guestName} · ${statusLabel(reservation.status, locale)} · ${reservation.source}`}
                  className={`cal-seg ${tone}${starts ? "" : " cal-seg-continues"}`}>
                  {starts ? (mode === "month" ? reservation.guestName.slice(0, 8) : reservation.guestName) : " "}
                </span>;
              })}
            </div>
          </td>;
        })}
      </tr>)}</tbody>
    </table>
    {icalEvents.length > 0 && <ul className="mt-3 grid gap-2" aria-label={t("owner.tl.icalList")}>
      {icalEvents.map((event) => <li key={event.id} data-testid={`ical-event-details-${event.id}`}
        className="rounded-lg border border-violet-200 bg-violet-50 p-3 text-sm text-violet-950">
        <strong>iCal · {cabins.find((cabin) => cabin.id === event.cabinId)?.name ?? t("owner.c.cabin")}</strong>
        <span> · {formatInstantInTimezone(event.startAt, timezone, locale)} – {formatInstantInTimezone(event.endAt, timezone, locale)}</span>
        <span> · {event.summary}</span>
      </li>)}
    </ul>}
  </div>;
}
