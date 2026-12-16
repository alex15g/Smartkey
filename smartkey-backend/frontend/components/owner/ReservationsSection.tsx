"use client";

import { useState } from "react";
import { formatDateTime } from "../../lib/booking";
import { addCalendarDays } from "../../lib/calendar-dates";
import { intlLocale, type MessageKey } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { statusLabel } from "../../lib/status";
import { wholeHourOr } from "../../lib/time-options";
import { clearReservationIdempotencyKey, getReservationIdempotencyKey } from "../../lib/reservationIdempotency";
import type { OwnerIcalEvent } from "../../lib/use-owner-calendar-data";
import { CalendarTimeline } from "./CalendarTimeline";
import { DateHourField, Field, SelectField } from "./OwnerFormParts";
import { ReservationCard } from "./ReservationCard";
import { StayTimeRequest, StayTimeRequestsPanel } from "./StayTimeRequestsPanel";
import { nextMonth, today } from "./owner-shared";
import type { Block, Box, Hold, OwnerContext, Reservation, Row } from "./owner-shared";

const STATUSES = ["PENDING", "CONFIRMED", "CHECKED_IN", "CHECKED_OUT", "OVERDUE", "CANCELLED", "REJECTED", "NO_SHOW"];
const SOURCES: [string, MessageKey][] = [
  ["DIRECT", "owner.rs.src.DIRECT"], ["MANUAL", "owner.rs.src.MANUAL"], ["AIRBNB_ICAL", "owner.rs.src.AIRBNB_ICAL"],
];

type Props = {
  ctx: OwnerContext; reservations: Reservation[]; calendarIcalEvents: OwnerIcalEvent[]; boxes: Box[]; messages: Row[];
  stayRequests: StayTimeRequest[]; loadStayRequests: () => Promise<void>;
};

export function ReservationsSection({ ctx, reservations, calendarIcalEvents, boxes, messages, stayRequests, loadStayRequests }: Props) {
  const { request, cabins, property, from, to, setFrom, setTo, setError, setNotice, run, act, load, selectedRangeQuery, refreshReservations, refreshOverview } = ctx;
  const t = useT();
  const locale = useLocale();
  const [reservationSearch, setReservationSearch] = useState("");
  const [reservationStatus, setReservationStatus] = useState("");
  const [reservationSource, setReservationSource] = useState("");
  const [reservationCabin, setReservationCabin] = useState("");
  const [calendarMode, setCalendarMode] = useState<"month" | "timeline">("timeline");
  const [blocks, setBlocks] = useState<Block[]>([]);
  const [holds, setHolds] = useState<Hold[]>([]);
  const [manualRangeError, setManualRangeError] = useState("");
  //new stays and holds start at the standard property hours
  const checkInHour = wholeHourOr(property?.checkInTime, "15:00");
  const checkOutHour = wholeHourOr(property?.checkOutTime, "11:00");

  //the arrows move the loaded range by the width of the open view, so the data follows the calendar
  function shiftRange(direction: number) {
    const step = (calendarMode === "month" ? 30 : 14) * direction;
    setFrom(addCalendarDays(from, step));
    setTo(addCalendarDays(to, step));
  }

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
      <div className="card grid gap-4 p-5 md:grid-cols-[1fr_1fr_auto]">
        <div className="field"><label htmlFor="from">{t("owner.rpt.from")}</label><input id="from" type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></div>
        <div className="field"><label htmlFor="to">{t("owner.rpt.to")}</label><input id="to" type="date" value={to} onChange={(e) => setTo(e.target.value)} /></div>
        <div className="cal-range-nav">
          <button type="button" className="button button-secondary cal-step" aria-label={t("owner.rs.prev")} title={t("owner.rs.prev")} onClick={() => shiftRange(-1)}>‹</button>
          <button type="button" className="button button-secondary" onClick={() => { setFrom(today); setTo(nextMonth); }}>{t("owner.rs.today")}</button>
          <button type="button" className="button button-secondary cal-step" aria-label={t("owner.rs.next")} title={t("owner.rs.next")} onClick={() => shiftRange(1)}>›</button>
          <button type="button" className="button" onClick={() => void refreshReservations()}>{t("owner.rpt.update")}</button>
          <button type="button" className="button button-secondary" onClick={() => void Promise.all([loadBlocks(), loadHolds()])}>{t("owner.rs.loadBlocks")}</button>
        </div>
      </div>
      {stayRequests.length > 0 && <article className="card p-5"><h2 className="text-xl font-bold">{t("owner.rc.stayRequests")}</h2><p className="mb-3 text-sm text-stone-500">{t("owner.rs.stayHint")}</p><StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={async () => { await refreshReservations(); await loadStayRequests(); }} onError={setError} /></article>}
      <article className="card p-5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div><h2 className="text-xl font-bold">{t("owner.rs.calendar")}</h2><p className="text-sm text-stone-500">{t("owner.rs.calendarHint")}</p></div>
          <div className="flex gap-2">
            <button type="button" className={`button ${calendarMode === "month" ? "" : "button-secondary"}`} aria-pressed={calendarMode === "month"} onClick={() => setCalendarMode("month")}>{t("owner.rs.month")}</button>
            <button type="button" className={`button ${calendarMode === "timeline" ? "" : "button-secondary"}`} aria-pressed={calendarMode === "timeline"} onClick={() => setCalendarMode("timeline")}>{t("owner.rs.timeline")}</button>
          </div>
        </div>
        <CalendarTimeline cabins={cabins} reservations={reservations} icalEvents={calendarIcalEvents} from={from}
          timezone={property?.timezone ?? "Europe/Bucharest"} mode={calendarMode} />
      </article>

      <article className="card p-5">
        <h2 className="text-xl font-bold">{t("owner.rs.list")}</h2><p className="text-sm text-stone-500">{t("owner.rs.listHint")}</p>
        <div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <Field name="reservationSearch" label={t("owner.rs.search")} value={reservationSearch} onChange={setReservationSearch} />
          <SelectField name="reservationCabinFilter" label={t("owner.c.cabin")} value={reservationCabin} optional
            options={[["", t("owner.ex.allCabinsShort")], ...cabins.map((c) => [c.id, c.name] as [string, string])]} onChange={setReservationCabin} />
          <SelectField name="reservationStatusFilter" label={t("owner.c.status")} value={reservationStatus} optional
            options={[["", t("owner.rs.allStatuses")], ...STATUSES.map((v) => [v, statusLabel(v, locale)] as [string, string])]} onChange={setReservationStatus} />
          <SelectField name="reservationSourceFilter" label={t("owner.rs.source")} value={reservationSource} optional
            options={[["", t("owner.rs.allSources")], ...SOURCES.map(([v, key]) => [v, t(key)] as [string, string])]} onChange={setReservationSource} />
        </div>
        <div className="mt-5 grid grid-cols-1 gap-3">
          {visibleReservations.map((reservation) => <ReservationCard key={reservation.id} row={reservation} boxes={boxes} messages={messages}
            stayRequests={stayRequests.filter((item) => item.reservationId === reservation.id)} request={request}
            onChanged={async () => { await refreshReservations(); await refreshOverview(); await loadStayRequests(); }} onError={setError} />)}
          {visibleReservations.length === 0 && <p className="notice notice-empty">{t("owner.rs.noMatch")}</p>}
        </div>
      </article>
      {/*the three create forms are tools used now and then, they open on demand so the list stays in reach*/}
      <details className="fold card p-5">
      <summary><span><span className="block text-lg">+ {t("owner.rs.addPanel")}</span><span className="block text-sm font-normal text-stone-500">{t("owner.rs.addPanelHint")}</span></span></summary>
      <div className="mt-4 grid gap-5">
      <div className="grid gap-5 lg:grid-cols-2"><article className="rounded-xl border border-stone-200 p-5"><h2 className="text-lg font-bold">{t("owner.rs.manual")}</h2><p className="text-sm text-stone-500">{t("owner.rs.manualHint")}</p><form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={async (event) => {
        event.preventDefault(); setError(""); setNotice(""); setManualRangeError("");
        const data = new FormData(event.currentTarget);
        if (String(data.get("checkOut")) <= String(data.get("checkIn"))) {
          setManualRangeError(t("owner.rs.manualReversed"));
          return;
        }
        const payload = { cabinId: String(data.get("cabinId")), guestName: String(data.get("guestName")), guestEmail: String(data.get("guestEmail")), guestCount: Number(data.get("guestCount")), checkIn: new Date(String(data.get("checkIn"))).toISOString(), checkOut: new Date(String(data.get("checkOut"))).toISOString() };
        try {
          const idempotencyKey = await getReservationIdempotencyKey(payload.cabinId, payload);
          await request("reservations/manual", { method: "POST", headers: { "Idempotency-Key": idempotencyKey }, body: JSON.stringify(payload) });
          clearReservationIdempotencyKey(payload.cabinId, idempotencyKey);
          setNotice(t("owner.rs.manualCreated"));
        } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.rs.manualFailed")); return; }
        try { await load(); await refreshReservations(); }
        catch (reason) { setError(reason instanceof Error ? t("owner.rs.calendarStale", { message: reason.message }) : t("owner.rs.calendarStaleShort")); }
      }}><SelectField name="cabinId" label={t("owner.c.cabin")} options={cabins.filter((c) => c.active).map((c) => [c.id, c.name])} /><Field name="guestName" label={t("owner.ie.guestName")} /><Field name="guestEmail" label={t("owner.ie.guestEmail")} type="email" /><Field name="guestCount" label={t("owner.ie.guestCount")} type="number" min="1" /><DateHourField id="checkIn" label="Check-in" defaultHour={checkInHour} /><DateHourField id="checkOut" label="Check-out" defaultHour={checkOutHour} />{manualRangeError && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{manualRangeError}</p>}<button className="button sm:col-span-2">{t("owner.ie.claimSubmit")}</button></form></article>
        <article className="rounded-xl border border-stone-200 p-5"><h2 className="text-lg font-bold">{t("owner.rs.block")}</h2><form className="mt-4 grid gap-3" onSubmit={(e) => act(e, `calendar/blocks/cabins/${String(new FormData(e.currentTarget).get("cabinId"))}`, "POST", (d) => ({ startAt: new Date(String(d.get("startAt"))).toISOString(), endAt: new Date(String(d.get("endAt"))).toISOString(), reason: String(d.get("reason")) }))}><SelectField name="cabinId" label={t("owner.c.cabin")} options={cabins.map((c) => [c.id, c.name])} /><div className="grid gap-3 sm:grid-cols-2"><Field name="startAt" label={t("owner.pr.start")} type="datetime-local" /><Field name="endAt" label={t("owner.pr.end")} type="datetime-local" /></div><Field name="reason" label={t("owner.rs.reason")} /><button className="button">{t("owner.rs.saveBlock")}</button></form><div className="mt-4 grid gap-2">{blocks.map((block) => <div className="flex items-center justify-between rounded-lg bg-stone-50 p-3 text-sm" key={block.id}><span>{block.reason} · {new Date(block.startAt).toLocaleDateString(intlLocale(locale))} – {new Date(block.endAt).toLocaleDateString(intlLocale(locale))}</span><button className="text-red-700 underline" onClick={() => void run(`calendar/blocks/${block.id}/cabins/${block.cabinId}`, "DELETE").then(loadBlocks)}>{t("owner.c.deleteAction")}</button></div>)}</div></article></div>
      <article className="grid gap-4 rounded-xl border border-stone-200 p-5"><div><h2 className="text-lg font-bold">{t("owner.rs.hold")}</h2><p className="text-sm text-stone-600">{t("owner.rs.holdHint")}</p></div><form className="grid gap-3 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); const form = event.currentTarget; const data = new FormData(form); try { await request("calendar/holds", { method: "POST", body: JSON.stringify({ cabinId: String(data.get("cabinId")), startAt: new Date(String(data.get("startAt"))).toISOString(), endAt: new Date(String(data.get("endAt"))).toISOString(), reason: String(data.get("reason")) }) }); form.reset(); await loadHolds(); await refreshReservations(); setNotice(t("owner.rs.holdCreated")); } catch (error) { setError(error instanceof Error ? error.message : t("owner.rs.holdFailed")); } }}><SelectField name="cabinId" label={t("owner.c.cabin")} options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="reason" label={t("owner.rs.holdReason")} /><DateHourField id="holdStartAt" name="startAt" label={t("owner.pr.start")} defaultHour={checkInHour} /><DateHourField id="holdEndAt" name="endAt" label={t("owner.pr.end")} defaultHour={checkOutHour} /><button className="button sm:col-span-2">{t("owner.rs.holdCreate")}</button></form><div className="grid gap-2">{holds.map((hold) => <div key={hold.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg bg-stone-50 p-3 text-sm"><span>{t("owner.rs.holdLine", { cabin: cabins.find((cabin) => cabin.id === hold.cabinId)?.name ?? "", reason: hold.reason, when: formatDateTime(hold.expiresAt, locale) })}</span><button className="text-red-700 underline" onClick={() => void request(`calendar/holds/${hold.id}`, { method: "DELETE" }).then(loadHolds)}>{t("owner.rs.release")}</button></div>)}{holds.length === 0 && <p className="notice">{t("owner.rs.noHolds")}</p>}</div></article>
      </div>
      </details>
    </section>;
}
