"use client";

import { useState } from "react";
import { clearReservationIdempotencyKey, getReservationIdempotencyKey } from "../../lib/reservationIdempotency";
import type { OwnerIcalEvent } from "../../lib/use-owner-calendar-data";
import { CalendarTimeline } from "./CalendarTimeline";
import { Field, SelectField } from "./OwnerFormParts";
import { ReservationCard } from "./ReservationCard";
import { StayTimeRequest, StayTimeRequestsPanel } from "./StayTimeRequestsPanel";
import type { Block, Box, Hold, OwnerContext, Reservation, Row } from "./owner-shared";

type Props = {
  ctx: OwnerContext; reservations: Reservation[]; calendarIcalEvents: OwnerIcalEvent[]; boxes: Box[]; messages: Row[];
  stayRequests: StayTimeRequest[]; loadStayRequests: () => Promise<void>;
};

export function ReservationsSection({ ctx, reservations, calendarIcalEvents, boxes, messages, stayRequests, loadStayRequests }: Props) {
  const { request, cabins, property, from, to, setFrom, setTo, setError, setNotice, run, act, load, selectedRangeQuery, refreshReservations, refreshOverview } = ctx;
  const [reservationSearch, setReservationSearch] = useState("");
  const [reservationStatus, setReservationStatus] = useState("");
  const [reservationSource, setReservationSource] = useState("");
  const [reservationCabin, setReservationCabin] = useState("");
  const [calendarMode, setCalendarMode] = useState<"month" | "timeline">("timeline");
  const [blocks, setBlocks] = useState<Block[]>([]);
  const [holds, setHolds] = useState<Hold[]>([]);

  async function loadBlocks() {
    const query = selectedRangeQuery();
    if (query) setBlocks(await request<Block[]>(`calendar/blocks?${query}`));
  }
  async function loadHolds() {
    const query = selectedRangeQuery();
    if (query) setHolds(await request<Hold[]>(`calendar/holds?${query}`));
  }

  const visibleReservations = reservations.filter((reservation) =>
    (!reservationStatus || reservation.status === reservationStatus)
    && (!reservationSource || reservation.source === reservationSource)
    && (!reservationCabin || reservation.cabinId === reservationCabin)
    && (!reservationSearch || `${reservation.guestName} ${reservation.guestEmail} ${reservation.cabinName ?? ""}`.toLocaleLowerCase().includes(reservationSearch.toLocaleLowerCase())));

  return <section className="mt-6 grid gap-5">
      <div className="card grid gap-4 p-5 md:grid-cols-[1fr_1fr_auto_auto]"><div className="field"><label htmlFor="from">De la</label><input id="from" type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></div><div className="field"><label htmlFor="to">Până la</label><input id="to" type="date" value={to} onChange={(e) => setTo(e.target.value)} /></div><button className="button self-end" onClick={() => void refreshReservations()}>Actualizează</button><button className="button button-secondary self-end" onClick={() => void Promise.all([loadBlocks(), loadHolds()])}>Încarcă blocări</button></div>
      {stayRequests.length > 0 && <article className="card p-5"><h2 className="text-xl font-bold">Cereri de check-in / check-out</h2><p className="mb-3 text-sm text-stone-500">Oaspeții au cerut un check-in mai devreme sau un check-out mai târziu. Aprobarea mută ora rezervării și valabilitatea codurilor.</p><StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={async () => { await refreshReservations(); await loadStayRequests(); }} onError={setError} /></article>}
      <article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">Calendar și listă</h2><p className="text-sm text-stone-500">Calendar lunar sau cronologie pentru toate cabanele, cu rezervări colorate după stare și sursă.</p></div><div className="flex gap-2"><button className={`button ${calendarMode === "month" ? "" : "button-secondary"}`} onClick={() => setCalendarMode("month")}>Lunar</button><button className={`button ${calendarMode === "timeline" ? "" : "button-secondary"}`} onClick={() => setCalendarMode("timeline")}>Cronologie</button></div></div><CalendarTimeline cabins={cabins} reservations={reservations} icalEvents={calendarIcalEvents} from={from} timezone={property?.timezone ?? "Europe/Bucharest"} mode={calendarMode} /><div className="mt-5 grid gap-3 sm:grid-cols-2 lg:grid-cols-4"><Field name="reservationSearch" label="Caută oaspete sau cabană" value={reservationSearch} onChange={setReservationSearch} /><SelectField name="reservationCabinFilter" label="Cabană" value={reservationCabin} options={[["", "Toate cabanele"], ...cabins.map((c) => [c.id, c.name] as [string, string])]} onChange={setReservationCabin} /><SelectField name="reservationStatusFilter" label="Stare" value={reservationStatus} options={[["", "Toate stările"], ...["PENDING", "CONFIRMED", "CHECKED_IN", "CHECKED_OUT", "OVERDUE", "CANCELLED", "REJECTED"].map((v) => [v, v] as [string, string])]} onChange={setReservationStatus} /><SelectField name="reservationSourceFilter" label="Sursă" value={reservationSource} options={[["", "Toate sursele"], ...["DIRECT", "MANUAL", "AIRBNB_ICAL"].map((v) => [v, v] as [string, string])]} onChange={setReservationSource} /></div><div className="mt-4 grid gap-3">{visibleReservations.map((reservation) => <ReservationCard key={reservation.id} row={reservation} boxes={boxes} messages={messages} stayRequests={stayRequests.filter((item) => item.reservationId === reservation.id)} request={request} onChanged={async () => { await refreshReservations(); await refreshOverview(); await loadStayRequests(); }} onError={setError} />)}{visibleReservations.length === 0 && <p className="notice">Nu există rezervări care să corespundă filtrelor și intervalului ales.</p>}</div></article>
      <div className="grid gap-5 lg:grid-cols-2"><article className="card p-5"><h2 className="text-lg font-bold">Adaugă rezervare manuală</h2><p className="text-sm text-stone-500">Rezervările manuale sunt confirmate imediat și verifică automat conflictele.</p><form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={async (event) => {
        event.preventDefault(); setError(""); setNotice("");
        const data = new FormData(event.currentTarget);
        const payload = { cabinId: String(data.get("cabinId")), guestName: String(data.get("guestName")), guestEmail: String(data.get("guestEmail")), guestCount: Number(data.get("guestCount")), checkIn: new Date(String(data.get("checkIn"))).toISOString(), checkOut: new Date(String(data.get("checkOut"))).toISOString() };
        try {
          const idempotencyKey = await getReservationIdempotencyKey(payload.cabinId, payload);
          await request("reservations/manual", { method: "POST", headers: { "Idempotency-Key": idempotencyKey }, body: JSON.stringify(payload) });
          clearReservationIdempotencyKey(payload.cabinId, idempotencyKey);
          setNotice("Rezervarea manuală a fost creată.");
        } catch (reason) { setError(reason instanceof Error ? reason.message : "Rezervarea nu a putut fi creată."); return; }
        try { await load(); await refreshReservations(); }
        catch (reason) { setError(reason instanceof Error ? `Rezervarea a fost creată, dar calendarul nu s-a actualizat: ${reason.message}` : "Rezervarea a fost creată, dar calendarul nu s-a actualizat."); }
      }}><SelectField name="cabinId" label="Cabană" options={cabins.filter((c) => c.active).map((c) => [c.id, c.name])} /><Field name="guestName" label="Nume oaspete" /><Field name="guestEmail" label="Email oaspete" type="email" /><Field name="guestCount" label="Număr oaspeți" type="number" min="1" /><Field name="checkIn" label="Check-in" type="datetime-local" /><Field name="checkOut" label="Check-out" type="datetime-local" /><button className="button sm:col-span-2">Creează rezervarea</button></form></article>
        <article className="card p-5"><h2 className="text-lg font-bold">Blochează perioada</h2><form className="mt-4 grid gap-3" onSubmit={(e) => act(e, `calendar/blocks/cabins/${String(new FormData(e.currentTarget).get("cabinId"))}`, "POST", (d) => ({ startAt: new Date(String(d.get("startAt"))).toISOString(), endAt: new Date(String(d.get("endAt"))).toISOString(), reason: String(d.get("reason")) }))}><SelectField name="cabinId" label="Cabană" options={cabins.map((c) => [c.id, c.name])} /><div className="grid gap-3 sm:grid-cols-2"><Field name="startAt" label="Început" type="datetime-local" /><Field name="endAt" label="Sfârșit" type="datetime-local" /></div><Field name="reason" label="Motiv" /><button className="button">Salvează blocarea</button></form><div className="mt-4 grid gap-2">{blocks.map((block) => <div className="flex items-center justify-between rounded-lg bg-stone-50 p-3 text-sm" key={block.id}><span>{block.reason} · {new Date(block.startAt).toLocaleDateString("ro-RO")} – {new Date(block.endAt).toLocaleDateString("ro-RO")}</span><button className="text-red-700 underline" onClick={() => void run(`calendar/blocks/${block.id}/cabins/${block.cabinId}`, "DELETE").then(loadBlocks)}>Șterge</button></div>)}</div></article></div>
      <article className="card grid gap-4 p-5"><div><h2 className="text-lg font-bold">Hold temporar pentru cerere externă</h2><p className="text-sm text-stone-600">Ține perioada rezervată până la 24 de ore. Expirarea eliberează automat calendarul.</p></div><form className="grid gap-3 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); const form = event.currentTarget; const data = new FormData(form); try { await request("calendar/holds", { method: "POST", body: JSON.stringify({ cabinId: String(data.get("cabinId")), startAt: new Date(String(data.get("startAt"))).toISOString(), endAt: new Date(String(data.get("endAt"))).toISOString(), reason: String(data.get("reason")) }) }); form.reset(); await loadHolds(); await refreshReservations(); setNotice("Holdul temporar a fost creat."); } catch (error) { setError(error instanceof Error ? error.message : "Holdul nu a putut fi creat."); } }}><SelectField name="cabinId" label="Cabană" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="reason" label="Motiv / referință cerere" /><Field name="startAt" label="Început" type="datetime-local" /><Field name="endAt" label="Sfârșit" type="datetime-local" /><button className="button sm:col-span-2">Creează hold (24 h)</button></form><div className="grid gap-2">{holds.map((hold) => <div key={hold.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg bg-stone-50 p-3 text-sm"><span>{cabins.find((cabin) => cabin.id === hold.cabinId)?.name} · {hold.reason} · expiră {new Date(hold.expiresAt).toLocaleString("ro-RO")}</span><button className="text-red-700 underline" onClick={() => void request(`calendar/holds/${hold.id}`, { method: "DELETE" }).then(loadHolds)}>Eliberează</button></div>)}{holds.length === 0 && <p className="notice">Nu există holduri active în perioada aleasă.</p>}</div></article>    </section>;
}
