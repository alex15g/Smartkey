"use client";

import { useEffect, useMemo, useState } from "react";
import { apiAvailability } from "@/lib/api/client";
import { addCalendarDays, dateInTimezone } from "@/lib/calendar-dates";
import {
  daysInMonth, firstOfMonth, isBlockedNight, mondayOffset, nextSelection, shiftMonth,
  type BlockedPeriod, type StayRange,
} from "@/lib/stay-range";

export function AvailabilityCalendar({ slug, cabinId, timezone, checkIn, checkOut, onSelect }: {
  slug: string; cabinId: string; timezone: string; checkIn: string; checkOut: string;
  onSelect: (range: StayRange) => void;
}) {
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
    apiAvailability(slug, cabinId, month, nextMonth).then((response) => {
      setPeriods((known) => {
        const fresh = response.unavailablePeriods.filter((period) =>
          !known.some((item) => item.checkIn === period.checkIn && item.checkOut === period.checkOut));
        return [...known, ...fresh];
      });
      setError("");
      setLoadedMonth(month);
    }).catch(() => setError("Calendarul de disponibilitate nu este disponibil momentan."));
  }, [slug, cabinId, month, nextMonth]);

  const ready = loadedMonth === month && !error;
  const selectingDeparture = checkIn !== "" && checkOut === "";
  const days = Array.from({ length: daysInMonth(month) }, (_, index) => addCalendarDays(month, index));

  function select(day: string) {
    const result = nextSelection({ checkIn, checkOut }, day, periods);
    setMessage(result.error);
    onSelect(result.range);
  }

  function dayState(day: string) {
    if (day === checkIn || day === checkOut) return "selectat";
    if (checkIn && checkOut && day > checkIn && day < checkOut) return "în interval";
    return isBlockedNight(day, periods) ? "indisponibil" : "disponibil";
  }

  function dayClass(day: string, state: string, disabled: boolean) {
    if (state === "selectat") return "bg-emerald-800 text-white";
    if (state === "în interval") return "bg-emerald-200 text-emerald-950";
    if (day < today) return "text-stone-300";
    if (state === "indisponibil") return "bg-rose-100 text-rose-800 line-through";
    return `bg-emerald-50 text-emerald-900 ${disabled ? "" : "hover:bg-emerald-100"}`;
  }

  return <section className="card p-6"><h2 className="text-xl font-bold">Disponibilitate</h2>
    <p className="mt-2 text-sm text-stone-600">Alege ziua de sosire, apoi ziua de plecare. Fus orar: {timezone}.</p>
    <div className="mt-4 flex items-center justify-between">
      <button type="button" className="button button-secondary" aria-label="Luna anterioară" disabled={month <= currentMonth}
        onClick={() => setMonth(shiftMonth(month, -1))}>←</button>
      <h3 className="font-bold capitalize">{new Date(`${month}T12:00:00Z`).toLocaleDateString("ro-RO", { month: "long", year: "numeric", timeZone: "UTC" })}</h3>
      <button type="button" className="button button-secondary" aria-label="Luna următoare" onClick={() => setMonth(nextMonth)}>→</button>
    </div>
    {error ? <p className="error mt-4" role="alert">{error}</p> : <div className="mt-4 grid grid-cols-7 gap-1 text-center text-sm">
      {["Lu", "Ma", "Mi", "Jo", "Vi", "Sâ", "Du"].map((day) => <span key={day} className="p-2 font-bold text-stone-600">{day}</span>)}
      {Array.from({ length: mondayOffset(month) }, (_, index) => <span key={`blank-${index}`} />)}
      {days.map((day) => {
        const state = dayState(day);
        //a blocked day can still be the departure day, the overlap check decides
        const disabled = !ready || day < today || (state === "indisponibil" && !selectingDeparture);
        return <button key={day} type="button" disabled={disabled} aria-pressed={state === "selectat"}
          aria-label={`${Number(day.slice(8))} ${new Date(`${day}T12:00:00Z`).toLocaleDateString("ro-RO", { month: "long", timeZone: "UTC" })}: ${state}`}
          className={`rounded-lg p-2 ${dayClass(day, state, disabled)}`} onClick={() => select(day)}>{Number(day.slice(8))}</button>;
      })}
    </div>}
    {message && <p className="error mt-3" role="alert">{message}</p>}
    <div className="mt-3 flex flex-wrap items-center justify-between gap-2 text-sm">
      <span>{checkIn ? `Sosire: ${checkIn}` : "Nicio dată aleasă"}{checkOut ? ` · Plecare: ${checkOut}` : ""}</span>
      {checkIn && <button type="button" className="underline underline-offset-4" onClick={() => { setMessage(""); onSelect({ checkIn: "", checkOut: "" }); }}>Resetează selecția</button>}
    </div>
    <p className="mt-3 text-xs text-stone-500">Disponibilitatea poate fi confirmată doar când trimiți cererea.</p>
  </section>;
}
