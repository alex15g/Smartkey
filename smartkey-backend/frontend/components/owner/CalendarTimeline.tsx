"use client";

import { useLocale, useT } from "../../lib/i18n/context";
import { statusLabel } from "../../lib/status";
import { addCalendarDays, calendarRangeInstants, formatCalendarDate, formatInstantInTimezone } from "../../lib/calendar-dates";
import { CalendarCabin, OwnerCalendarReservation, OwnerIcalEvent } from "../../lib/use-owner-calendar-data";

const CABIN_COLUMN_REM = 9;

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

  return <div className="mt-4 overflow-x-auto">
    <div className="mb-2 flex flex-wrap gap-3 text-xs" aria-label={t("owner.tl.legend")}>
      <span className="rounded bg-emerald-800 px-2 py-1 text-white">{t("owner.tl.online")}</span>
      <span className="rounded bg-sky-700 px-2 py-1 text-white">{t("owner.tl.manual")}</span>
      <span className="rounded bg-violet-700 px-2 py-1 text-white">{t("owner.tl.ical")}</span>
      <span className="rounded bg-amber-200 px-2 py-1 text-amber-950">{t("owner.tl.pending")}</span>
    </div>
    {/*fixed column widths in rem keep the cells the same size at any zoom or viewport, the container scrolls sideways*/}
    <table className="table-fixed border-collapse text-center text-xs" data-testid="owner-calendar-table"
      style={{ width: `calc(${CABIN_COLUMN_REM}rem + ${dayCount} * ${dayColumnRem}rem)` }}>
      <colgroup><col style={{ width: `${CABIN_COLUMN_REM}rem` }} />
        {days.map((day) => <col key={day} style={{ width: `${dayColumnRem}rem` }} />)}
      </colgroup>
      <thead><tr><th className="sticky left-0 z-10 bg-white p-2 text-left">{t("owner.c.cabin")}</th>
        {days.map((day) => <th key={day} className="whitespace-nowrap border-b p-2">{formatCalendarDate(day, locale)}</th>)}
      </tr></thead>
      <tbody>{cabins.map((cabin) => <tr key={cabin.id}>
        <th className="sticky left-0 z-10 truncate border-b bg-white p-2 text-left" title={cabin.name}>{cabin.name}</th>
        {days.map((day) => {
          const bounds = calendarRangeInstants(day, day, timezone);
          if (!bounds) return <td key={day} className="h-12 border-b p-1" />;
          const dayStart = Date.parse(bounds.from);
          const dayEnd = Date.parse(bounds.to);
          const dayReservations = reservations.filter((reservation) => reservation.cabinId === cabin.id
            && Date.parse(reservation.checkIn) < dayEnd && Date.parse(reservation.checkOut) > dayStart);
          const dayEvents = icalEvents.filter((event) => event.cabinId === cabin.id
            && Date.parse(event.startAt) < dayEnd && Date.parse(event.endAt) > dayStart);
          return <td key={day} className="h-12 overflow-hidden border-b p-1 align-top">
            <div className="grid gap-1">
              {dayEvents.map((event) => <span key={event.id} data-testid={`ical-event-${event.id}`}
                title={`iCal · ${event.summary}`} className="truncate rounded-md bg-violet-700 px-1 py-2 text-white">
                iCal{mode === "timeline" ? ` · ${event.summary}` : ""}
              </span>)}
              {dayReservations.map((reservation) => {
                const tone = reservation.status === "PENDING" ? "bg-amber-200 text-amber-950"
                  : reservation.source === "AIRBNB_ICAL" ? "bg-violet-700 text-white"
                    : reservation.source === "MANUAL" ? "bg-sky-700 text-white" : "bg-emerald-800 text-white";
                return <span key={reservation.id} title={`${reservation.guestName} · ${statusLabel(reservation.status, locale)} · ${reservation.source}`}
                  className={`truncate rounded-md px-1 py-2 ${tone}`}>
                  {mode === "month" ? reservation.guestName.slice(0, 8) : reservation.guestName}
                </span>;
              })}
              {!dayEvents.length && !dayReservations.length && <span className="rounded-md bg-stone-50 px-1 py-2 text-stone-300">·</span>}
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
