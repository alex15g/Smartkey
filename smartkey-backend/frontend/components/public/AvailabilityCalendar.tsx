"use client";

import { useEffect, useMemo, useState } from "react";
import { apiAvailability } from "@/lib/api/client";

export function AvailabilityCalendar({ slug, cabinId, timezone }: { slug: string; cabinId: string; timezone: string }) {
  const monthStart = useMemo(() => new Date(new Date().getFullYear(), new Date().getMonth(), 1), []);
  const from = dateKey(monthStart);
  const to = dateKey(addDays(monthStart, 41));
  const [unavailable, setUnavailable] = useState<{ checkIn: string; checkOut: string }[]>([]);
  const [error, setError] = useState("");
  useEffect(() => {
    apiAvailability(slug, cabinId, from, to).then((response) => setUnavailable(response.unavailablePeriods))
      .catch(() => setError("Calendarul de disponibilitate nu este disponibil momentan."));
  }, [slug, cabinId, from, to]);
  const days = Array.from({ length: 42 }, (_, index) => addDays(monthStart, index));
  function blocked(day: Date) {
    const date = dateKey(day);
    return unavailable.some((period) => date >= period.checkIn && date < period.checkOut);
  }
  return <section className="card p-6"><h2 className="text-xl font-bold">Disponibilitate · {monthStart.toLocaleDateString("ro-RO", { month: "long", year: "numeric" })}</h2>
    <p className="mt-2 text-sm text-stone-600">Datele indisponibile sunt preluate de la server. Fus orar: {timezone}.</p>
    {error ? <p className="error mt-4" role="alert">{error}</p> : <div className="mt-4 grid grid-cols-7 gap-1 text-center text-sm">
      {["Lu", "Ma", "Mi", "Jo", "Vi", "Sâ", "Du"].map((day) => <span key={day} className="p-2 font-bold text-stone-600">{day}</span>)}
      {days.map((day) => <span key={day.toISOString()} aria-label={`${day.toLocaleDateString("ro-RO", { day: "numeric", month: "long" })}: ${blocked(day) ? "indisponibil" : "fără rezervare blocantă"}`}
        className={`rounded-lg p-2 ${day.getMonth() !== monthStart.getMonth() ? "text-stone-300" : blocked(day) ? "bg-rose-100 text-rose-800 line-through" : "bg-emerald-50 text-emerald-900"}`}>{day.getDate()}</span>)}
    </div>}
    <p className="mt-3 text-xs text-stone-500">Disponibilitatea poate fi confirmată doar când trimiți cererea.</p>
  </section>;
}

function addDays(date: Date, days: number) {
  const next = new Date(date);
  next.setDate(next.getDate() + days);
  return next;
}

function dateKey(date: Date) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}
