"use client";

import { useEffect, useMemo, useState } from "react";
import { apiAvailability } from "@/lib/api/client";
import { addCalendarDays, dateInTimezone } from "@/lib/calendar-dates";
import { intlLocale, type MessageKey } from "@/lib/i18n";
import { useLocale, useT } from "@/lib/i18n/context";
import {
  daysInMonth, firstOfMonth, isBlockedNight, mondayOffset, nextSelection, OVERLAP_MESSAGE, shiftMonth,
  type BlockedPeriod, type StayRange,
} from "@/lib/stay-range";

export function AvailabilityCalendar({ slug, cabinId, timezone, checkIn, checkOut, onSelect }: {
  slug: string; cabinId: string; timezone: string; checkIn: string; checkOut: string;
  onSelect: (range: StayRange) => void;
}) {
  const t = useT();
  const locale = intlLocale(useLocale());
  const today = useMemo(() => dateInTimezone(new Date().toISOString(), timezone), [timezone]);
  const currentMonth = firstOfMonth(today);
  const [month, setMonth] = useState(() => (checkIn > today ? firstOfMonth(checkIn) : currentMonth));
  //periods are collected over the visited months so a range can span months
  const [periods, setPeriods] = useState<BlockedPeriod[]>([]);
  const [loadedMonth, setLoadedMonth] = useState("");
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const nextMonth = shiftMonth(month, 1);
  useEffect(() => {
    //a late answer for a month that is no longer shown must not change the state
    let current = true;
    apiAvailability(slug, cabinId, month, nextMonth).then((response) => {
      if (!current) return;
      setPeriods((known) => {
        const fresh = response.unavailablePeriods.filter((period) =>
          !known.some((item) => item.checkIn === period.checkIn && item.checkOut === period.checkOut));
        return [...known, ...fresh];
      });
      setError("");
      setLoadedMonth(month);
    }).catch(() => { if (current) setError(t("calendar.error")); });
    return () => { current = false; };
  }, [slug, cabinId, month, nextMonth, t]);

  const ready = loadedMonth === month && !error;
  const selectingDeparture = checkIn !== "" && checkOut === "";
  const days = Array.from({ length: daysInMonth(month) }, (_, index) => addCalendarDays(month, index));

  function select(day: string) {
    const result = nextSelection({ checkIn, checkOut }, day, periods);
    //the range helper has a stable romanian text, the screen shows the chosen language
    setMessage(result.error === OVERLAP_MESSAGE ? t("calendar.overlap") : result.error);
    onSelect(result.range);
  }

  function dayState(day: string) {
    if (day === checkIn || day === checkOut) return "selected";
    if (checkIn && checkOut && day > checkIn && day < checkOut) return "inRange";
    return isBlockedNight(day, periods) ? "blocked" : "available";
  }

  function dayClass(day: string, state: string, disabled: boolean) {
    if (state === "selected") return "bg-emerald-800 text-white";
    if (state === "inRange") return "bg-emerald-300 text-emerald-950";
    //a past day is only a faint outline, a free day is a filled green tile
    if (day < today) return "bg-transparent text-stone-400";
    if (state === "blocked") return "bg-[var(--danger-bg)] text-[var(--danger-fg)] line-through";
    return `bg-emerald-100 font-semibold text-emerald-950 ring-1 ring-inset ring-emerald-200 ${disabled ? "" : "hover:bg-emerald-200"}`;
  }

  return <section className="card p-6"><h2 className="font-display sub-title">{t("calendar.title")}</h2>
    <p className="mt-2 text-sm text-stone-600">{t("calendar.help", { timezone })}</p>
    <div className="mt-4 flex items-center justify-between">
      <button type="button" className="button button-secondary cal-nav" aria-label={t("calendar.prev")} disabled={month <= currentMonth}
        onClick={() => setMonth(shiftMonth(month, -1))}><Chevron direction="left" /></button>
      <h3 className="cal-month">{new Date(`${month}T12:00:00Z`).toLocaleDateString(locale, { month: "long", year: "numeric", timeZone: "UTC" })}</h3>
      <button type="button" className="button button-secondary cal-nav" aria-label={t("calendar.next")} onClick={() => setMonth(nextMonth)}><Chevron direction="right" /></button>
    </div>
    {error ? <p className="error mt-4" role="alert">{error}</p> : <div className="mt-4 grid grid-cols-[repeat(7,minmax(0,1fr))] gap-1 text-center text-sm">
      {t("calendar.weekdays").split(",").map((day) => <span key={day} className="min-w-0 truncate p-1 font-bold text-stone-600 sm:p-2">{day}</span>)}
      {Array.from({ length: mondayOffset(month) }, (_, index) => <span key={`blank-${index}`} />)}
      {days.map((day) => {
        const state = dayState(day);
        //a blocked day can still be the departure day, the overlap check decides
        const disabled = !ready || day < today || (state === "blocked" && !selectingDeparture);
        return <button key={day} type="button" disabled={disabled} aria-pressed={state === "selected"}
          aria-label={`${Number(day.slice(8))} ${new Date(`${day}T12:00:00Z`).toLocaleDateString(locale, { month: "long", timeZone: "UTC" })}: ${t(`calendar.state.${state}` as MessageKey)}`}
          className={`cal-day aspect-square min-w-0 rounded-lg p-0 ${dayClass(day, state, disabled)}`} onClick={() => select(day)}>{Number(day.slice(8))}</button>;
      })}
    </div>}
    {!error && <ul className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-xs text-stone-600">
      <li className="flex items-center gap-1.5"><span aria-hidden="true" className="h-3 w-3 rounded bg-emerald-100 ring-1 ring-emerald-400" />{t("calendar.legend.free")}</li>
      <li className="flex items-center gap-1.5"><span aria-hidden="true" className="h-3 w-3 rounded bg-[var(--danger-bg)] ring-1 ring-red-700/40" />{t("calendar.legend.busy")}</li>
      <li className="flex items-center gap-1.5"><span aria-hidden="true" className="h-3 w-3 rounded bg-transparent ring-1 ring-stone-300" />{t("calendar.legend.past")}</li>
    </ul>}
    {message && <p className="error mt-3" role="alert">{message}</p>}
    <div className="mt-3 flex flex-wrap items-center justify-between gap-2 text-sm">
      <span>{checkIn ? t("calendar.arrival", { date: checkIn }) : t("calendar.none")}{checkOut ? ` · ${t("calendar.departure", { date: checkOut })}` : ""}</span>
      {checkIn && <button type="button" className="text-link inline-flex min-h-11 items-center" onClick={() => { setMessage(""); onSelect({ checkIn: "", checkOut: "" }); }}>{t("calendar.reset")}</button>}
    </div>
    <p className="mt-3 text-xs text-stone-500">{t("calendar.note")}</p>
  </section>;
}

function Chevron({ direction }: { direction: "left" | "right" }) {
  return <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
    <path d={direction === "left" ? "M12.5 4.5 7 10l5.5 5.5" : "M7.5 4.5 13 10l-5.5 5.5"} />
  </svg>;
}
