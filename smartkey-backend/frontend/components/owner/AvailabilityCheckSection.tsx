"use client";

import { FormEvent, useState } from "react";
import { propertyInstant } from "../../lib/calendar-dates";
import { Field, Rows, SelectField } from "./OwnerFormParts";
import type { AvailabilityResult, Block, Hold, OwnerContext, Reservation, Row } from "./owner-shared";

export function AvailabilityCheckSection({ ctx }: { ctx: OwnerContext }) {
  const { request, cabins, property, setError } = ctx;
  const [availabilityResult, setAvailabilityResult] = useState<AvailabilityResult | null>(null);
  const [checkingAvailability, setCheckingAvailability] = useState(false);

  async function checkExternalAvailability(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setError(""); setAvailabilityResult(null);
    const data = new FormData(event.currentTarget);
    const cabinId = String(data.get("externalCabinId"));
    const checkIn = String(data.get("externalCheckIn"));
    const checkOut = String(data.get("externalCheckOut"));
    if (!property || !cabinId || !checkIn || !checkOut || checkOut <= checkIn) {
      setError("Alege cabana și o perioadă validă.");
      return;
    }
    setCheckingAvailability(true);
    try {
      const from = propertyInstant(checkIn, property.checkInTime, property.timezone);
      const to = propertyInstant(checkOut, property.checkOutTime, property.timezone);
      const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}&cabinId=${encodeURIComponent(cabinId)}`;
      const [reservationRows, blockRows, holdRows, eventRows] = await Promise.all([
        request<Reservation[]>(`reservations?${query}`),
        request<Block[]>(`calendar/blocks?${query}`),
        request<Hold[]>(`calendar/holds?${query}`),
        request<Row[]>(`ical/events?${query}`),
      ]);
      setAvailabilityResult({
        cabinName: cabins.find((cabin) => cabin.id === cabinId)?.name ?? "Cabană",
        checkIn, checkOut, reservations: reservationRows, blocks: blockRows, holds: holdRows, events: eventRows,
      });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Verificarea disponibilității nu a reușit.");
    } finally {
      setCheckingAvailability(false);
    }
  }

  if (!property) return null;
  return <section className="mt-6 grid gap-5"><form className="card grid gap-4 p-5 sm:grid-cols-3" onSubmit={checkExternalAvailability}><SelectField name="externalCabinId" label="Cabană" options={cabins.filter((cabin) => cabin.active).map((cabin) => [cabin.id, cabin.name])} /><Field name="externalCheckIn" label="Check-in" type="date" /><Field name="externalCheckOut" label="Check-out" type="date" /><p className="text-sm text-stone-600 sm:col-span-2">Verifică rezervările, blocările interne și evenimentele iCal importate pentru fusul orar al proprietății.</p><button className="button self-end" disabled={checkingAvailability || cabins.length === 0}>{checkingAvailability ? "Se verifică…" : "Verifică disponibilitatea"}</button></form>{availabilityResult && <article className="card p-5"><h2 className="text-xl font-bold">{availabilityResult.cabinName}: {availabilityResult.reservations.length + availabilityResult.blocks.length + availabilityResult.holds.length + availabilityResult.events.length === 0 ? "Perioada pare liberă" : "Au fost găsite suprapuneri"}</h2><p className="mt-1 text-sm text-stone-600">{availabilityResult.checkIn} – {availabilityResult.checkOut}. Confirmă disponibilitatea cu sursa externă înainte de a promite rezervarea.</p><Rows rows={[...availabilityResult.reservations.map((row) => ({ ...row, source: "Rezervare" })), ...availabilityResult.blocks.map((row) => ({ ...row, source: "Blocare" })), ...availabilityResult.holds.map((row) => ({ ...row, source: "Hold" })), ...availabilityResult.events.map((row) => ({ ...row, source: "iCal" }))] as unknown as Row[]} empty="Nicio suprapunere găsită." fields={["source", "guestName", "reason", "summary", "checkIn", "checkOut", "startAt", "endAt", "status"]} /></article>}</section>;
}
