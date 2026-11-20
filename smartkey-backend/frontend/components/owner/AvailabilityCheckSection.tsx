"use client";

import { FormEvent, useState } from "react";
import { addCalendarDays, propertyInstant } from "../../lib/calendar-dates";
import { useT } from "../../lib/i18n/context";
import { checkOutNotAfterCheckIn } from "../../lib/stay-range";
import { Field, Rows, SelectField } from "./OwnerFormParts";
import type { AvailabilityResult, Block, Hold, OwnerContext, Reservation, Row } from "./owner-shared";

export function AvailabilityCheckSection({ ctx }: { ctx: OwnerContext }) {
  const { request, cabins, property, setError } = ctx;
  const t = useT();
  const [availabilityResult, setAvailabilityResult] = useState<AvailabilityResult | null>(null);
  const [checkingAvailability, setCheckingAvailability] = useState(false);
  const [checkInDate, setCheckInDate] = useState("");
  const [checkOutDate, setCheckOutDate] = useState("");
  const reversedDates = checkOutNotAfterCheckIn(checkInDate, checkOutDate);

  async function checkExternalAvailability(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setError(""); setAvailabilityResult(null);
    const data = new FormData(event.currentTarget);
    const cabinId = String(data.get("externalCabinId"));
    const checkIn = String(data.get("externalCheckIn"));
    const checkOut = String(data.get("externalCheckOut"));
    if (reversedDates) return;
    if (!property || !cabinId || !checkIn || !checkOut) {
      setError(t("owner.av.invalid"));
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
        cabinName: cabins.find((cabin) => cabin.id === cabinId)?.name ?? t("owner.c.cabin"),
        checkIn, checkOut, reservations: reservationRows, blocks: blockRows, holds: holdRows, events: eventRows,
      });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t("owner.av.failed"));
    } finally {
      setCheckingAvailability(false);
    }
  }

  if (!property) return null;
  return <section className="mt-6 grid gap-5"><form className="card grid gap-4 p-5 sm:grid-cols-3" onSubmit={checkExternalAvailability}><SelectField name="externalCabinId" label={t("owner.c.cabin")} options={cabins.filter((cabin) => cabin.active).map((cabin) => [cabin.id, cabin.name])} /><Field name="externalCheckIn" label="Check-in" type="date" value={checkInDate} onChange={setCheckInDate} /><Field name="externalCheckOut" label="Check-out" type="date" value={checkOutDate} onChange={setCheckOutDate} min={checkInDate ? addCalendarDays(checkInDate, 1) : undefined} />{reversedDates && <p className="text-sm text-red-700 sm:col-span-3" role="alert">{t("owner.av.reversed")}</p>}<p className="text-sm text-stone-600 sm:col-span-2">{t("owner.av.hint")}</p><button className="button self-end" disabled={checkingAvailability || cabins.length === 0}>{checkingAvailability ? t("owner.av.checking") : t("owner.av.check")}</button></form>{availabilityResult && <article className="card p-5"><h2 className="text-xl font-bold">{availabilityResult.cabinName}: {availabilityResult.reservations.length + availabilityResult.blocks.length + availabilityResult.holds.length + availabilityResult.events.length === 0 ? t("owner.av.free") : t("owner.av.overlaps")}</h2><p className="mt-1 text-sm text-stone-600">{availabilityResult.checkIn} – {availabilityResult.checkOut}. {t("owner.av.confirmExternal")}</p><Rows rows={[...availabilityResult.reservations.map((row) => ({ ...row, source: t("owner.av.rowReservation") })), ...availabilityResult.blocks.map((row) => ({ ...row, source: t("owner.av.rowBlock") })), ...availabilityResult.holds.map((row) => ({ ...row, source: t("owner.av.rowHold") })), ...availabilityResult.events.map((row) => ({ ...row, source: t("owner.av.rowIcal") }))] as unknown as Row[]} empty={t("owner.av.noOverlap")} fields={["source", "guestName", "reason", "summary", "checkIn", "checkOut", "startAt", "endAt", "status"]} /></article>}</section>;
}
